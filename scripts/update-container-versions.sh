#!/usr/bin/env bash
set -euo pipefail
props="container-versions.properties"
workspace_root="$(cd "$(dirname "$0")/../.." && pwd)"

echo "Checking for container image version updates..."

fetch_tags() {
    local repository="$1"
    curl -s "https://hub.docker.com/v2/repositories/$repository/tags?page_size=100&ordering=last_updated" 2>/dev/null \
        | grep -o '"name":"[^"]*"' | sed 's/"name":"//;s/"//'
}

highest_version() {
    sort -V | tail -1
}

fetch_latest_tag() {
    local image="$1"
    local filter="$2"
    fetch_tags "library/$image" | grep -E "$filter" | highest_version
}

fetch_latest_org_tag() {
    local org="$1"
    local image="$2"
    fetch_tags "$org/$image" | grep -E '^[0-9]+\.[0-9]+\.[0-9]+$' | highest_version
}

append_workspace_event_if_configured() {
    local message="$1"
    bash "$workspace_root/scripts/append-workspace-event.sh" "$message"
}

update_version() {
    local key="$1" current="$2" latest="$3"
    if [ -z "$latest" ]; then
        echo "  $key: $current (no matching tag found)"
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

latest_trivy=$(fetch_latest_org_tag "aquasec" "trivy")
latest_pulsar=$(fetch_latest_org_tag "apachepulsar" "pulsar")
latest_keycloak=$(fetch_latest_org_tag "keycloak" "keycloak")
latest_postgres=$(fetch_latest_tag "postgres" "^[0-9]+$")
# A server version with its Alpine base, so a new NATS server arrives as a reviewed bump, never silently under a floating tag.
latest_nats=$(fetch_latest_tag "nats" "^[0-9]+\.[0-9]+\.[0-9]+-alpine[0-9.]+$")

if [ -n "$latest_trivy" ] && [ "$latest_trivy" != "$trivy" ] && [ "$(printf '%s\n%s\n' "$trivy" "$latest_trivy" | highest_version)" = "$latest_trivy" ]; then
    digest=$(curl -fsSL --max-time 30 "https://hub.docker.com/v2/repositories/aquasec/trivy/tags/$latest_trivy" | jq -er '.digest | select(test("^sha256:[0-9a-f]{64}$"))')
    scanner=modules/security/scan/src/main/kotlin/sollecitom/libs/swissknife/security/scan/TrivyImageScanner.kt
    sed -i '' -e "s/DEFAULT_TRIVY_DIGEST = \"[^\"]*\"/DEFAULT_TRIVY_DIGEST = \"$digest\"/" \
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
