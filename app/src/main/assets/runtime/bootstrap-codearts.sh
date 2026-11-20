#!/usr/bin/env bash
# Run inside Debian 12 or Ubuntu 24.04 ARM64 PRoot as root.
set -Eeuo pipefail
INSTALLER_URL="https://cnnorth4-cloudide-marketplace.obs.cn-north-4.myhuaweicloud.com/codearts/cli_tui/install_script/install.sh"

[[ "$(uname -s)" == "Linux" ]] || { echo "Expected Linux userland" >&2; exit 10; }
[[ "$(uname -m)" == "aarch64" || "$(uname -m)" == "arm64" ]] || { echo "Expected ARM64" >&2; exit 11; }
command -v dpkg >/dev/null 2>&1 || { echo "dpkg is required" >&2; exit 12; }
[[ "$(dpkg --print-architecture)" == "arm64" ]] || { echo "Expected dpkg arm64" >&2; exit 13; }
[[ -r /etc/os-release ]] || { echo "/etc/os-release missing" >&2; exit 14; }
. /etc/os-release
case "${ID:-}:${VERSION_ID:-}" in
  debian:12|ubuntu:24.04) ;;
  *) echo "Unsupported first-stage rootfs: ${ID:-unknown} ${VERSION_ID:-unknown}" >&2; exit 15 ;;
esac

export HOME=/root DEBIAN_FRONTEND=noninteractive
apt-get update
apt-get install -y --no-install-recommends bash ca-certificates curl file tar unzip xz-utils util-linux
installer="$(mktemp)"
trap 'rm -f "$installer"' EXIT
curl --fail --location --silent --show-error --proto '=https' --tlsv1.2 "$INSTALLER_URL" --output "$installer"
[[ -s "$installer" ]] || { echo "Official installer was empty" >&2; exit 16; }
bash "$installer"
export PATH="$HOME/.codeartsdoer/installers:$PATH"
command -v codearts >/dev/null 2>&1 || { echo "CodeArts CLI not installed" >&2; exit 17; }
codearts --version
codearts help >/dev/null
echo "CLI bootstrap completed; authorization is separate."
