#!/usr/bin/env bash
# Checks update-container-versions.sh against stubbed Docker Hub answers, in a sandbox laid out like the workspace: the
# script's own copy, the workspace's release-age helper, the properties, and one Kotlin file per image declaring its version
# and digest constants. Run it from swissknife inside the workspace, whose scripts/release-age.sh it copies.
set -uo pipefail

script="$(cd "$(dirname "$0")" && pwd)/update-container-versions.sh"
release_age_helper="$(cd "$(dirname "$0")/../.." && pwd)/scripts/release-age.sh"
[ -f "$release_age_helper" ] || { echo "No release-age helper at $release_age_helper: run this from swissknife inside the workspace." >&2; exit 2; }
sandbox=$(mktemp -d)
trap 'rm -rf "$sandbox"' EXIT
mkdir -p "$sandbox/shims"
repo="$sandbox/workspace/swissknife"
day=$(( 24 * 60 * 60 ))
now=$(date -u +%s)
failures=0

fail() { echo "FAILED: $1" >&2; failures=$(( failures + 1 )); }
digest() { printf 'sha256:%s' "$(printf "$1%.0s" {1..64})"; }
pinned=$(digest a)
newer=$(digest b)
higher=$(digest c)

# Each image: its key, Docker Hub repository, current tag, Kotlin file and its version and digest constant names.
images=(
    "trivy|aquasec/trivy|0.77.0|modules/security/scan/src/main/kotlin/sollecitom/libs/swissknife/security/scan/TrivyImageScanner.kt|DEFAULT_TRIVY_VERSION|DEFAULT_TRIVY_DIGEST"
    "pulsar|apachepulsar/pulsar|5.0.2|modules/pulsar/test/utils/src/main/kotlin/sollecitom/libs/swissknife/pulsar/test/utils/PulsarContainerExtensions.kt|DEFAULT_PULSAR_DOCKER_IMAGE_VERSION|DEFAULT_PULSAR_DOCKER_IMAGE_DIGEST"
    "keycloak|keycloak/keycloak|26.8.4|modules/keycloak/container/src/main/kotlin/sollecitom/libs/swissknife/keycloak/container/Keycloak.kt|defaultImageVersion|defaultImageDigest"
    "postgres|library/postgres|19|modules/sql/postgres/container/src/main/kotlin/sollecitom/libs/swissknife/sql/postgres/container/PostgresContainer.kt|defaultImageVersion|defaultImageDigest"
    "nats|library/nats|2.15.4-alpine3.25|modules/nats/test/utils/src/main/kotlin/sollecitom/libs/swissknife/nats/test/utils/NatsContainerAdapter.kt|DEFAULT_IMAGE_VERSION|DEFAULT_IMAGE_DIGEST"
)

# A fresh sandbox: every image on its current tag, pinned to the digest Docker Hub has carried for 30 days.
fresh() {
    rm -rf "$sandbox/workspace" "$sandbox/hub" && mkdir -p "$repo/scripts" "$sandbox/workspace/scripts" "$sandbox/hub"
    cp "$script" "$repo/scripts/"
    cp "$release_age_helper" "$sandbox/workspace/scripts/"
    printf '#!/usr/bin/env bash\nprintf "%%s\\n" "$*" >> "%s/events"\n' "$sandbox" > "$sandbox/workspace/scripts/append-workspace-event.sh"
    : > "$sandbox/events"
    : > "$repo/container-versions.properties"
    local image key repository tag file version_constant digest_constant
    for image in "${images[@]}"; do
        IFS='|' read -r key repository tag file version_constant digest_constant <<< "$image"
        printf '%s=%s\n' "$key" "$tag" >> "$repo/container-versions.properties"
        mkdir -p "$repo/$(dirname "$file")"
        printf 'object Fixture {\n    const val %s = "%s"\n    private const val %s = "%s"\n}\n' "$version_constant" "$tag" "$digest_constant" "$pinned" > "$repo/$file"
        tags "$repository" "$tag|30|$pinned"
    done
}

# Docker Hub's tag list for a repository: one "tag|age in days|digest" argument per tag; an age of "unknown" gives no push time.
tags() {
    local repository="$1" entry name age tag_digest pushed results=""
    shift
    for entry in "$@"; do
        IFS='|' read -r name age tag_digest <<< "$entry"
        if [ "$age" = unknown ]; then pushed="someday"; else pushed=$(jq -rn --argjson seconds "$(( now - age * day ))" '$seconds | todate'); fi
        results+="{\"name\":\"$name\",\"tag_last_pushed\":\"$pushed\",\"digest\":\"$tag_digest\"},"
    done
    printf '{"results":[%s]}\n' "${results%,}" > "$sandbox/hub/${repository//\//_}.json"
}

# The curl shim answers each tag list request from the sandbox's Docker Hub files.
cat > "$sandbox/shims/curl" <<SHIM
#!/usr/bin/env bash
for argument in "\$@"; do
    case "\$argument" in
        https://hub.docker.com/v2/repositories/*/tags*) repository="\${argument#https://hub.docker.com/v2/repositories/}"; repository="\${repository%/tags*}"; cat "$sandbox/hub/\${repository//\//_}.json"; exit 0 ;;
    esac
done
exit 22
SHIM
chmod +x "$sandbox/shims/curl"

# Runs the script with the minimum release age in $age (seconds, none when empty) and the names in $skip, as the workspace update sets them.
age=""
skip=""
run() {
    output=$( cd "$repo" && PATH="$sandbox/shims:$PATH" WORKSPACE_MINIMUM_RELEASE_AGE_SECONDS="$age" WORKSPACE_SKIP_RELEASE_AGE_FOR="$skip" bash scripts/update-container-versions.sh 2>&1 )
    exit_code=$?
}
week=$(( 7 * day ))

constant() { sed -nE "s/.*[^A-Za-z0-9_]$2 = \"([^\"]*)\".*/\1/p" "$repo/$1"; }
pulsar_file=modules/pulsar/test/utils/src/main/kotlin/sollecitom/libs/swissknife/pulsar/test/utils/PulsarContainerExtensions.kt
postgres_file=modules/sql/postgres/container/src/main/kotlin/sollecitom/libs/swissknife/sql/postgres/container/PostgresContainer.kt

# Nothing new: every pin stays.
fresh; run
[ "$exit_code" -eq 0 ] || fail "nothing new: exit $exit_code: $output"
[ "$(constant "$pulsar_file" DEFAULT_PULSAR_DOCKER_IMAGE_DIGEST)" = "$pinned" ] || fail "nothing new keeps the pin"

# Under a seven-day minimum release age, the current tag pushed again eight days ago: its new digest is pinned, and the summary hears of it.
age=$week
fresh; tags apachepulsar/pulsar "5.0.2|8|$newer"; run
[ "$exit_code" -eq 0 ] || fail "an old enough re-push: exit $exit_code: $output"
[ "$(constant "$pulsar_file" DEFAULT_PULSAR_DOCKER_IMAGE_DIGEST)" = "$newer" ] || fail "an old enough re-push pins its digest"
[ "$(constant "$pulsar_file" DEFAULT_PULSAR_DOCKER_IMAGE_VERSION)" = 5.0.2 ] || fail "an old enough re-push keeps the version"
grep -qx 'Container image pulsar digest refreshed: 5.0.2' "$sandbox/events" || fail "an old enough re-push is a summary event"

# The current tag pushed again two days ago: the pin stays, and the digest held back is named, with the pin it isn't replacing and how to take it now.
fresh; tags library/postgres "19|2|$newer"; run
[ "$exit_code" -eq 0 ] || fail "a young re-push: exit $exit_code: $output"
[ "$(constant "$postgres_file" defaultImageDigest)" = "$pinned" ] || fail "a young re-push keeps the pin"
case "$output" in *"Holding back container image postgres: not upgrading to 19@$newer (currently 19@$pinned) until "*" UTC (pushed "*" UTC; minimum release age 7d); to take it now, add --skip-release-age-for=postgres"*) ;; *) fail "a young re-push names the digest held back: $output" ;; esac

# A higher tag first pushed two days ago is held back; one pushed eight days ago is adopted with its digest.
fresh; tags apachepulsar/pulsar "5.0.2|30|$pinned" "5.0.3|8|$higher" "5.0.4|2|$newer"; run
[ "$exit_code" -eq 0 ] || fail "a higher tag: exit $exit_code: $output"
[ "$(constant "$pulsar_file" DEFAULT_PULSAR_DOCKER_IMAGE_VERSION)" = 5.0.3 ] || fail "the highest old enough tag is adopted"
[ "$(constant "$pulsar_file" DEFAULT_PULSAR_DOCKER_IMAGE_DIGEST)" = "$higher" ] || fail "an adopted tag is pinned by its own digest"
grep -qx 'pulsar=5.0.3' "$repo/container-versions.properties" || fail "an adopted tag is recorded in the properties"
held_line="Holding back container image pulsar: not upgrading to 5.0.4 (currently 5.0.2) until $(jq -rn --argjson seconds "$(( (now - 2 * day + week + 59) / 60 * 60 ))" '$seconds | strftime("%Y-%m-%d %H:%M UTC")') (pushed $(jq -rn --argjson seconds "$(( now - 2 * day ))" '$seconds | strftime("%Y-%m-%d %H:%M UTC")'); minimum release age 7d); to take it now, add --skip-release-age-for=pulsar"
printf '%s\n' "$output" | grep -Fxq "$held_line" || fail "a young higher tag is named as held back, with the tag it isn't replacing and how to take it now: $output"

# A tag with no push time can't be checked for its age, so it's held back, saying so.
fresh; tags apachepulsar/pulsar "5.0.2|30|$pinned" "5.0.4|unknown|$newer"; run
[ "$(constant "$pulsar_file" DEFAULT_PULSAR_DOCKER_IMAGE_VERSION)" = 5.0.2 ] || fail "a tag of unknown age is held back"
case "$output" in *"Holding back container image pulsar: not upgrading to 5.0.4 (currently 5.0.2): its age is unknown (Docker Hub gives no push time), so its 7d minimum release age can't be checked; to take it now, add --skip-release-age-for=pulsar"*) ;; *) fail "a tag of unknown age is named as held back: $output" ;; esac

# --skip-release-age-for takes the named image's young tag and young digest now, saying so, and no other image's.
skip=pulsar,postgres
fresh; tags apachepulsar/pulsar "5.0.2|30|$pinned" "5.0.3|8|$higher" "5.0.4|2|$newer"; tags library/postgres "19|2|$newer"; tags aquasec/trivy "0.77.0|30|$pinned" "0.78.0|2|$newer"; run
[ "$exit_code" -eq 0 ] || fail "images named to take now: exit $exit_code: $output"
[ "$(constant "$pulsar_file" DEFAULT_PULSAR_DOCKER_IMAGE_VERSION)" = 5.0.4 ] && [ "$(constant "$pulsar_file" DEFAULT_PULSAR_DOCKER_IMAGE_DIGEST)" = "$newer" ] || fail "a named image's young tag is adopted"
case "$output" in *"Allowing container image pulsar 5.0.4 before its minimum release age: --skip-release-age-for=pulsar"*) ;; *) fail "a named image's young tag is reported let in: $output" ;; esac
[ "$(constant "$postgres_file" defaultImageDigest)" = "$newer" ] || fail "a named image's young digest is pinned"
case "$output" in *"Allowing container image postgres 19@$newer before its minimum release age: --skip-release-age-for=postgres"*) ;; *) fail "a named image's young digest is reported let in: $output" ;; esac
grep -qx 'trivy=0.77.0' "$repo/container-versions.properties" || fail "an image not named keeps its minimum release age"
case "$output" in *"Holding back container image trivy: not upgrading to 0.78.0"*) ;; *) fail "an image not named is still held back: $output" ;; esac
fresh; tags apachepulsar/pulsar "5.0.2|30|$pinned" "5.0.4|unknown|$newer"; run
[ "$(constant "$pulsar_file" DEFAULT_PULSAR_DOCKER_IMAGE_VERSION)" = 5.0.4 ] || fail "a named image's tag of unknown age is adopted"
fresh; tags apachepulsar/pulsar "5.0.2|30|$pinned" "5.0.3|8|$higher"; run
case "$output" in *"Allowing"*) fail "an old enough tag is adopted without a word of the name: $output" ;; esac
# The name lifts the age only: a young tag it takes whose digest Docker Hub doesn't give still fails the run, pinning nothing.
fresh; tags apachepulsar/pulsar "5.0.2|30|$pinned" "5.0.4|2|"; run
[ "$exit_code" -ne 0 ] && [ "$(constant "$pulsar_file" DEFAULT_PULSAR_DOCKER_IMAGE_VERSION)" = 5.0.2 ] || fail "a named tag with no valid digest still fails: $exit_code"
case "$output" in *"pulsar: Docker Hub gave no valid digest for 5.0.4"*) ;; *) fail "a named tag with no valid digest is named: $output" ;; esac
skip=""

# With no minimum release age, a young tag is adopted, a young digest pinned at once, and a tag of unknown age adopted: the age is never looked at.
age=""
fresh; tags apachepulsar/pulsar "5.0.2|30|$pinned" "5.0.4|0|$newer"; tags library/postgres "19|0|$newer"; tags aquasec/trivy "0.77.0|30|$pinned" "0.78.0|unknown|$higher"; run
[ "$exit_code" -eq 0 ] || fail "no minimum age: exit $exit_code: $output"
[ "$(constant "$pulsar_file" DEFAULT_PULSAR_DOCKER_IMAGE_VERSION)" = 5.0.4 ] || fail "no minimum age adopts a young tag"
[ "$(constant "$postgres_file" defaultImageDigest)" = "$newer" ] || fail "no minimum age pins a young digest at once"
grep -qx 'trivy=0.78.0' "$repo/container-versions.properties" || fail "no minimum age adopts a tag of unknown age"
case "$output" in *"Holding back"*|*"Allowing"*) fail "no minimum age holds nothing back: $output" ;; esac
# With no minimum release age the script needs nothing from the workspace but its event script; with one, a missing helper fails the run, saying so.
fresh; rm "$sandbox/workspace/scripts/release-age.sh"; tags apachepulsar/pulsar "5.0.2|30|$pinned" "5.0.4|0|$newer"; run
[ "$exit_code" -eq 0 ] && [ "$(constant "$pulsar_file" DEFAULT_PULSAR_DOCKER_IMAGE_VERSION)" = 5.0.4 ] || fail "no minimum age runs without the helper: $exit_code $output"
fresh; rm "$sandbox/workspace/scripts/release-age.sh"; age=$week; run; age=""
[ "$exit_code" -ne 0 ] && [ "$(constant "$pulsar_file" DEFAULT_PULSAR_DOCKER_IMAGE_DIGEST)" = "$pinned" ] || fail "a minimum age without the helper fails: $exit_code"
case "$output" in *"A minimum release age needs the workspace's "*"/scripts/release-age.sh, which isn't there"*) ;; *) fail "a missing helper is named: $output" ;; esac
age=$week

# A higher tag whose digest Docker Hub doesn't give fails, rather than pinning nothing; so does a minimum release age the script can't read.
fresh; tags apachepulsar/pulsar "5.0.2|30|$pinned" "5.0.3|8|"; run
[ "$exit_code" -ne 0 ] || fail "a missing digest fails the run"
[ "$(constant "$pulsar_file" DEFAULT_PULSAR_DOCKER_IMAGE_VERSION)" = 5.0.2 ] || fail "a missing digest keeps the version"
fresh; age=7d; run; age=$week
[ "$exit_code" -ne 0 ] && [ "$(constant "$pulsar_file" DEFAULT_PULSAR_DOCKER_IMAGE_DIGEST)" = "$pinned" ] || fail "a minimum release age that isn't in seconds fails the run: $exit_code"
case "$output" in *"WORKSPACE_MINIMUM_RELEASE_AGE_SECONDS must be a whole number of seconds, not '7d'"*) ;; *) fail "an unreadable minimum release age names its variable: $output" ;; esac

# The current tag without a digest keeps its pin, with a warning, and the run goes on to the other images.
fresh; tags apachepulsar/pulsar "5.0.2|30|"; tags library/postgres "19|8|$newer"; run
[ "$exit_code" -eq 0 ] || fail "a missing digest on the current tag: exit $exit_code: $output"
[ "$(constant "$pulsar_file" DEFAULT_PULSAR_DOCKER_IMAGE_DIGEST)" = "$pinned" ] || fail "a missing digest on the current tag keeps the pin"
case "$output" in *"pulsar: kept the pin of 5.0.2 (Docker Hub gave no valid digest for it)"*) ;; *) fail "a missing digest on the current tag is named: $output" ;; esac
[ "$(constant "$postgres_file" defaultImageDigest)" = "$newer" ] || fail "a missing digest on one image doesn't stop the others"

# A Kotlin file whose digest constant was renamed fails, rather than leaving the image unpinned.
fresh; sed -i.bak 's/DEFAULT_IMAGE_DIGEST/IMAGE_DIGEST_RENAMED/' "$repo/modules/nats/test/utils/src/main/kotlin/sollecitom/libs/swissknife/nats/test/utils/NatsContainerAdapter.kt"; run
[ "$exit_code" -ne 0 ] || fail "a renamed digest constant fails the run"

# The real Kotlin files declare every constant the script reads.
real_repo="$(cd "$(dirname "$script")/.." && pwd)"
for image in "${images[@]}"; do
    IFS='|' read -r key repository tag file version_constant digest_constant <<< "$image"
    [[ "$(sed -nE "s/.*[^A-Za-z0-9_]$digest_constant = \"([^\"]*)\".*/\1/p" "$real_repo/$file")" =~ ^sha256:[0-9a-f]{64}$ ]] || fail "$file pins $key by a digest in $digest_constant"
    [ "$(sed -nE "s/.*[^A-Za-z0-9_]$version_constant = \"([^\"]*)\".*/\1/p" "$real_repo/$file")" = "$(sed -n "s/^$key=//p" "$real_repo/container-versions.properties")" ] || fail "$file declares the version of $key the properties record"
done

if [ "$failures" -gt 0 ]; then
    echo "update-container-versions.sh: $failures check(s) failed" >&2
    exit 1
fi
echo "update-container-versions.sh: all checks passed"
