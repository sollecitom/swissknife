#!/usr/bin/env bash
set -euo pipefail
props="container-versions.properties"
workspace_root="$(cd "$(dirname "$0")/../.." && pwd)"
# A release is adopted only once Docker Hub has carried it for the run's minimum release age, none unless the workspace update sets one, and --skip-release-age-for
# takes an image now by its key here (the workspace's release-age.sh, which a run with no minimum age doesn't need).
readonly release_age_helper="$workspace_root/scripts/release-age.sh"
if [ -f "$release_age_helper" ]; then
    source "$release_age_helper"
    minimum_release_age_seconds=$(release_age_minimum_seconds) || exit 1
elif [ -z "${WORKSPACE_MINIMUM_RELEASE_AGE_SECONDS:-}" ] || [ "$WORKSPACE_MINIMUM_RELEASE_AGE_SECONDS" = 0 ]; then
    minimum_release_age_seconds=0
else
    echo "A minimum release age needs the workspace's $release_age_helper, which isn't there" >&2
    exit 1
fi
adoptable_until_epoch_seconds=$(( $(date -u +%s) - minimum_release_age_seconds ))
readonly tab=$'\t'
readonly release_version_filter='^[0-9]+\.[0-9]+\.[0-9]+$'
readonly digest_filter='^sha256:[0-9a-f]{64}$'

echo "Checking for container image version updates..."

# One line per tag: its name, when Docker Hub last pushed it (epoch seconds, or "unknown") and its index digest. The push time
# belongs to the tag's current digest, so a re-pushed tag counts as a new release.
fetch_tags() {
    local repository="$1"
    curl -s "https://hub.docker.com/v2/repositories/$repository/tags?page_size=100&ordering=last_updated" 2>/dev/null \
        | jq -r '.results[]? | [.name, (try (.tag_last_pushed | sub("\\.[0-9]+Z$"; "Z") | fromdateiso8601 | tostring) catch "unknown"), (.digest // "")] | @tsv' 2>/dev/null || true
}

highest_version() {
    sort -V | tail -1
}

is_higher_version() {
    local candidate="$1" reference="$2"
    [ "$candidate" != "$reference" ] && [ "$(printf '%s\n%s\n' "$candidate" "$reference" | highest_version)" = "$candidate" ]
}

# Whether a release pushed at the given time (epoch seconds, or "unknown") may be adopted for its age: always with no minimum release age, whose age is never
# looked at; otherwise only at a known time at least that long ago.
is_old_enough() {
    local pushed_epoch_seconds="$1"
    [ "$minimum_release_age_seconds" -eq 0 ] && return 0
    [[ "$pushed_epoch_seconds" =~ ^[0-9]+$ ]] && [ "$pushed_epoch_seconds" -le "$adoptable_until_epoch_seconds" ]
}

# Every line starts with "Holding back", which the workspace update collects into its summary, and ends with the flag that takes the release now.
print_held_release() {
    local key="$1" release="$2" current="$3" pushed_epoch_seconds="$4"
    if ! [[ "$pushed_epoch_seconds" =~ ^[0-9]+$ ]]; then
        echo "Holding back container image $key: not upgrading to $release (currently $current): $(release_age_unknown_clause "Docker Hub gives no push time" "$minimum_release_age_seconds" "$key")"
    else
        echo "Holding back container image $key: not upgrading to $release (currently $current) $(release_age_held_clause pushed "$pushed_epoch_seconds" "$minimum_release_age_seconds" "$key")"
    fi
}

# Sets release_tag, release_pushed and release_digest to the highest tag matching the filter that is either the current one,
# old enough, or taken now by --skip-release-age-for=<key>, and prints a line for each higher tag held back. The current tag
# always qualifies, so a tag adopted before the age rule is never downgraded.
resolve_release() {
    local key="$1" current="$2" repository="$3" filter="$4"
    local matching="" name pushed digest
    release_tag=""
    release_pushed=""
    release_digest=""

    while IFS="$tab" read -r name pushed digest; do
        if [[ $name =~ $filter ]]; then
            matching+="$name$tab$pushed$tab$digest"$'\n'
        fi
    done < <(fetch_tags "$repository")
    if [ -z "$matching" ]; then
        echo "  $key: no tag of $repository matches $filter" >&2
        exit 1
    fi

    while IFS="$tab" read -r name pushed digest; do
        if [ "$name" = "$current" ] || is_old_enough "$pushed" || release_age_skipped_for "$key"; then
            if [ -z "$release_tag" ] || is_higher_version "$name" "$release_tag"; then
                release_tag="$name"
                release_pushed="$pushed"
                release_digest="$digest"
            fi
        fi
    done <<< "${matching%$'\n'}"
    if [ -n "$release_tag" ] && [ "$release_tag" != "$current" ] && ! is_old_enough "$release_pushed"; then
        release_age_allowing_line "container image $key $release_tag" "$key"
    fi

    while IFS="$tab" read -r name pushed digest; do
        if is_higher_version "$name" "${release_tag:-$current}" && is_higher_version "$name" "$current" && ! is_old_enough "$pushed"; then
            print_held_release "$key" "$name" "$current" "$pushed"
        fi
    done < <(printf '%s' "$matching" | sort -t "$tab" -k1,1Vr)
}

append_workspace_event_if_configured() {
    local message="$1"
    bash "$workspace_root/scripts/append-workspace-event.sh" "$message"
}

# The value of the Kotlin string constant [name] in [file]; fails when the file declares none, so a renamed constant never
# leaves an image unpinned without notice.
kotlin_constant() {
    local file="$1" name="$2" value
    value=$(sed -nE "s/.*[^A-Za-z0-9_]$name = \"([^\"]*)\".*/\1/p" "$file")
    if [ -z "$value" ]; then
        echo "  $file declares no constant $name" >&2
        exit 1
    fi
    printf '%s\n' "$value"
}

set_kotlin_constant() {
    local file="$1" name="$2" value="$3"
    sed -i.bak -E "s/([^A-Za-z0-9_]$name = \")[^\"]*\"/\1$value\"/" "$file" && rm "$file.bak"
    if [ "$(kotlin_constant "$file" "$name")" != "$value" ]; then
        echo "  $file: $name was not set to $value" >&2
        exit 1
    fi
}

set_property() {
    local key="$1" value="$2"
    sed -i.bak "s/^$key=.*/$key=$value/" "$props" && rm "$props.bak"
}

# Moves one image to the highest tag old enough to adopt, pinned by its digest. When the tag stays the same but Docker Hub
# carries a new digest for it, the new digest is pinned once it is old enough; until then the current pin stays, so under a
# minimum release age a tag pushed again more often than that keeps its old pin, which fails safe. With no minimum release
# age, a new digest is pinned on the first run that sees it, so a tag Docker Hub re-pushes often gets a new pin on every run.
update_image() {
    local key="$1" repository="$2" filter="$3" file="$4" version_constant="$5" digest_constant="$6"
    local current current_digest

    current=$(sed -n "s/^$key=//p" "$props")
    current_digest=$(kotlin_constant "$file" "$digest_constant")
    resolve_release "$key" "$current" "$repository" "$filter"

    if [ -z "$release_tag" ]; then
        echo "  $key: $current (no matching tag is old enough)"
    elif [ "$release_tag" != "$current" ] && ! is_higher_version "$release_tag" "$current"; then
        echo "  $key: kept $current (highest tag found was older: $release_tag)"
    elif [ "$release_tag" != "$current" ] && ! [[ $release_digest =~ $digest_filter ]]; then
        echo "  $key: Docker Hub gave no valid digest for $release_tag" >&2
        exit 1
    elif [ "$release_tag" != "$current" ]; then
        local message="$key: $current → $release_tag"
        echo "  $message"
        append_workspace_event_if_configured "$message"
        set_property "$key" "$release_tag"
        set_kotlin_constant "$file" "$version_constant" "$release_tag"
        set_kotlin_constant "$file" "$digest_constant" "$release_digest"
    elif ! [[ $release_digest =~ $digest_filter ]]; then
        echo "  $key: kept the pin of $current (Docker Hub gave no valid digest for it)" >&2
    elif [ "$release_digest" = "$current_digest" ]; then
        echo "  $key: $current (up to date)"
    elif is_old_enough "$release_pushed" || release_age_skipped_for "$key"; then
        is_old_enough "$release_pushed" || release_age_allowing_line "container image $key $current@$release_digest" "$key"
        local message="Container image $key digest refreshed: $current"
        echo "  $message"
        append_workspace_event_if_configured "$message"
        set_kotlin_constant "$file" "$digest_constant" "$release_digest"
    else
        print_held_release "$key" "$current@$release_digest" "$current@$current_digest" "$release_pushed"
    fi
}

readonly main_sources=src/main/kotlin/sollecitom/libs/swissknife
update_image trivy aquasec/trivy "$release_version_filter" \
    "modules/security/scan/$main_sources/security/scan/TrivyImageScanner.kt" DEFAULT_TRIVY_VERSION DEFAULT_TRIVY_DIGEST
update_image pulsar apachepulsar/pulsar "$release_version_filter" \
    "modules/pulsar/test/utils/$main_sources/pulsar/test/utils/PulsarContainerExtensions.kt" DEFAULT_PULSAR_DOCKER_IMAGE_VERSION DEFAULT_PULSAR_DOCKER_IMAGE_DIGEST
update_image keycloak keycloak/keycloak "$release_version_filter" \
    "modules/keycloak/container/$main_sources/keycloak/container/Keycloak.kt" defaultImageVersion defaultImageDigest
update_image postgres library/postgres '^[0-9]+$' \
    "modules/sql/postgres/container/$main_sources/sql/postgres/container/PostgresContainer.kt" defaultImageVersion defaultImageDigest
# A server version with its Alpine base, so a new NATS server arrives as a reviewed bump, never silently under a floating tag.
update_image nats library/nats '^[0-9]+\.[0-9]+\.[0-9]+-alpine[0-9.]+$' \
    "modules/nats/test/utils/$main_sources/nats/test/utils/NatsContainerAdapter.kt" DEFAULT_IMAGE_VERSION DEFAULT_IMAGE_DIGEST

echo "Done."
