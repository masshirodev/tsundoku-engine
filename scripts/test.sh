#!/usr/bin/env bash
# Runs the Gradle test suite in a throwaway JDK 21 container, as the
# Dockerfile's build stage does, so nothing needs installing on the host and
# no Gradle daemon or JVM is left running afterwards: on a machine where
# another JVM runs as the same user (Suwayomi, an IDE), "kill the java
# processes" after a host build is not something to do casually. The Gradle
# cache grows to gigabytes; point GRADLE_CACHE elsewhere to keep it off the
# default, ${XDG_CACHE_HOME:-$HOME/.cache}/tsundoku-engine/gradle.
#
# Behind a proxy (HTTPS_PROXY or https_proxy set), Gradle, the wrapper and
# getAndroid.sh's curl go through it. A container does not inherit the host's
# proxy, so on a network that inspects TLS the wrapper's first download fails
# on a certificate the JDK does not trust; trusting that certificate instead
# would hand every download to the network doing the inspecting. Java ignores
# the proxy variables, so they become JVM properties too, and the container
# shares the host's network, since a proxy often listens on the host's loopback.
set -euo pipefail

cd "$(dirname "$0")/.."
cache="${GRADLE_CACHE:-${XDG_CACHE_HOME:-$HOME/.cache}/tsundoku-engine/gradle}"
mkdir -p "$cache"
docker build -q -t tsundoku-engine-test -f scripts/test.Dockerfile scripts >/dev/null

proxy=()
url="${HTTPS_PROXY:-${https_proxy:-}}"
if [ -n "$url" ]; then
	hostport="${url#*://}"
	hostport="${hostport##*@}"
	hostport="${hostport%%/*}"
	host="${hostport%:*}"
	port="${hostport##*:}"
	[ "$port" != "$hostport" ] || port=80
	jvm="-Dhttps.proxyHost=$host -Dhttps.proxyPort=$port -Dhttp.proxyHost=$host -Dhttp.proxyPort=$port"
	jvm="$jvm -Dhttp.nonProxyHosts=localhost|127.*|[::1]"
	proxy=(--network host
		-e "HTTPS_PROXY=$url" -e "https_proxy=$url" -e "HTTP_PROXY=$url" -e "http_proxy=$url"
		-e "NO_PROXY=localhost,127.0.0.1,::1" -e "no_proxy=localhost,127.0.0.1,::1"
		-e "JAVA_TOOL_OPTIONS=$jvm")
fi

docker run --rm \
	"${proxy[@]}" \
	--user "$(id -u):$(id -g)" \
	-e HOME=/gradle-home \
	-e GRADLE_USER_HOME=/gradle-home \
	-v "$cache:/gradle-home" \
	-v "$PWD:/work" \
	-w /work \
	tsundoku-engine-test \
	bash -c '[ -f AndroidCompat/lib/android.jar ] || ./AndroidCompat/getAndroid.sh; ./gradlew --no-daemon "$@"' \
	-- "${@:-test}"
