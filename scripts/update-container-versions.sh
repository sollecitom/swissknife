#!/usr/bin/env bash
set -euo pipefail
props="container-versions.properties"
workspace_root="$(cd "$(dirname "$0")/../.." && pwd)"
# A release is adopted only once Docker Hub has carried it this long, so a malicious release can be found and pulled before we pin it (Trivy 0.69.4 to 0.69.6 were malicious on Docker Hub from 19 to 23 March 2026).
readonly minimum_release_age_days=7
adoptable_until_epoch_seconds=$(( $(date -u +%s) - minimum_release_age_days * 24 * 60 * 60 ))
readonly tab=$'\t'
readonly release_version_filter='^[0-9]+\.[0-9]+\.[0-9]+$'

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

is_old_enough() {
    local pushed_epoch_seconds="$1"
    [[ "$pushed_epoch_seconds" =~ ^[0-9]+$ ]] && [ "$pushed_epoch_seconds" -le "$adoptable_until_epoch_seconds" ]
}

# GNU date (Linux) and BSD date (macOS) spell the same conversion differently.
if date --version >/dev/null 2>&1; then
    utc_time() { date -u -d "@$1" '+%Y-%m-%d %H:%M UTC'; }
else
    utc_time() { date -u -r "$1" '+%Y-%m-%d %H:%M UTC'; }
fi

print_held_release() {
    local key="$1" tag="$2" pushed_epoch_seconds="$3"
    if ! [[ "$pushed_epoch_seconds" =~ ^[0-9]+$ ]]; then
        echo "  $key: holding back $tag (Docker Hub gives no push time, so its age is unknown)"
    else
        echo "  $key: holding back $tag until $(utc_time $(( pushed_epoch_seconds + minimum_release_age_days * 24 * 60 * 60 ))) (pushed $(utc_time "$pushed_epoch_seconds"); minimum release age $minimum_release_age_days days)"
    fi
}

# Sets release_tag and release_digest to the highest tag matching the filter that is either the current one or old enough,
# and prints a line for each higher tag held back. The current tag always qualifies, so a tag adopted before the age rule
# is never downgraded.
resolve_release() {
    local key="$1" current="$2" repository="$3" filter="$4"
    local matching="" name pushed digest
    release_tag=""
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
        if [ "$name" = "$current" ] || is_old_enough "$pushed"; then
            if [ -z "$release_tag" ] || is_higher_version "$name" "$release_tag"; then
                release_tag="$name"
                release_digest="$digest"
            fi
        fi
    done <<< "${matching%$'\n'}"

    while IFS="$tab" read -r name pushed digest; do
        if is_higher_version "$name" "${release_tag:-$current}" && is_higher_version "$name" "$current" && ! is_old_enough "$pushed"; then
            print_held_release "$key" "$name" "$pushed"
        fi
    done < <(printf '%s' "$matching" | sort -t "$tab" -k1,1Vr)
}

append_workspace_event_if_configured() {
    local message="$1"
    bash "$workspace_root/scripts/append-workspace-event.sh" "$message"
}

update_version() {
    local key="$1" current="$2" latest="$3"
    if [ -z "$latest" ]; then
        echo "  $key: $current (no matching tag is old enough)"
    elif [ "$current" = "$latest" ]; then
        echo "  $key: $current (up to date)"
    elif [ "$(printf '%s\n%s\n' "$current" "$latest" | highest_version)" = "$current" ]; then
        echo "  $key: kept $current (highest tag found was older: $latest)"
    else
        local message="$key: $current → $latest"
        echo "  $message"
        append_workspace_event_if_configured "$message"
        sed -i '' "s/^$key=.*/$key=$latest/" "$props"
    fi
}

source "$props"

resolve_release "trivy" "$trivy" "aquasec/trivy" "$release_version_filter"
latest_trivy="$release_tag"
latest_trivy_digest="$release_digest"
resolve_release "pulsar" "$pulsar" "apachepulsar/pulsar" "$release_version_filter"
latest_pulsar="$release_tag"
resolve_release "keycloak" "$keycloak" "keycloak/keycloak" "$release_version_filter"
latest_keycloak="$release_tag"
resolve_release "postgres" "$postgres" "library/postgres" '^[0-9]+$'
latest_postgres="$release_tag"
# A server version with its Alpine base, so a new NATS server arrives as a reviewed bump, never silently under a floating tag.
resolve_release "nats" "$nats" "library/nats" '^[0-9]+\.[0-9]+\.[0-9]+-alpine[0-9.]+$'
latest_nats="$release_tag"

if [ -n "$latest_trivy" ] && [ "$latest_trivy" != "$trivy" ] && [ "$(printf '%s\n%s\n' "$trivy" "$latest_trivy" | highest_version)" = "$latest_trivy" ]; then
    # The digest comes from the same Docker Hub record as the push time the age rule checked.
    if [[ ! $latest_trivy_digest =~ ^sha256:[0-9a-f]{64}$ ]]; then
        echo "  trivy: Docker Hub gave no valid digest for $latest_trivy" >&2
        exit 1
    fi
    scanner=modules/security/scan/src/main/kotlin/sollecitom/libs/swissknife/security/scan/TrivyImageScanner.kt
    sed -i '' -e "s/DEFAULT_TRIVY_DIGEST = \"[^\"]*\"/DEFAULT_TRIVY_DIGEST = \"$latest_trivy_digest\"/" \
        -e "s/DEFAULT_TRIVY_VERSION = \"[^\"]*\"/DEFAULT_TRIVY_VERSION = \"$latest_trivy\"/" "$scanner"
fi
update_version "trivy" "$trivy" "$latest_trivy"
update_version "pulsar" "$pulsar" "$latest_pulsar"
update_version "keycloak" "$keycloak" "$latest_keycloak"
update_version "postgres" "$postgres" "$latest_postgres"
update_version "nats" "$nats" "$latest_nats"

sed -i '' "s/DEFAULT_PULSAR_DOCKER_IMAGE_VERSION = \"[^\"]*\"/DEFAULT_PULSAR_DOCKER_IMAGE_VERSION = \"$(grep '^pulsar=' "$props" | cut -d= -f2)\"/" \
    modules/pulsar/test/utils/src/main/kotlin/sollecitom/libs/swissknife/pulsar/test/utils/PulsarContainerExtensions.kt
sed -i '' "s/defaultImageVersion = \"[0-9][0-9]*\.[0-9]*\.[0-9]*\"/defaultImageVersion = \"$(grep '^keycloak=' "$props" | cut -d= -f2)\"/" \
    modules/keycloak/container/src/main/kotlin/sollecitom/libs/swissknife/keycloak/container/Keycloak.kt
sed -i '' "s/const val defaultImageVersion = \"[0-9]*\"/const val defaultImageVersion = \"$(grep '^postgres=' "$props" | cut -d= -f2)\"/" \
    modules/sql/postgres/container/src/main/kotlin/sollecitom/libs/swissknife/sql/postgres/container/PostgresContainer.kt
sed -i '' "s/DEFAULT_IMAGE_VERSION = \"[^\"]*\"/DEFAULT_IMAGE_VERSION = \"$(grep '^nats=' "$props" | cut -d= -f2)\"/" \
    modules/nats/test/utils/src/main/kotlin/sollecitom/libs/swissknife/nats/test/utils/NatsContainerAdapter.kt

echo "Done."
