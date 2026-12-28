#!/usr/bin/env bash
# Disposable Ubuntu 24.04 amd64 container only. Mount an empty /kit with docker.asc.
set -euo pipefail
cd /kit
test -f /.dockerenv
test "$(dpkg --print-architecture)" = amd64
grep -qx 'VERSION_CODENAME=noble' /etc/os-release
export DEBIAN_FRONTEND=noninteractive
case "${1:-}" in
  collect)
    test ! -e debs
    echo '1500c1f56fa9e26b9b8f42452a553675796ade0807cdce11975eb98170b3a570  docker.asc' | sha256sum -c -
    apt-get -o APT::Update::Error-Mode=any update
    mkdir debs
    apt-get install --download-only --no-install-recommends -y ca-certificates
    cp /var/cache/apt/archives/*.deb debs/
    apt-get install --no-install-recommends -y ca-certificates
    echo 'deb [arch=amd64 signed-by=/kit/docker.asc] https://download.docker.com/linux/ubuntu noble stable' > /etc/apt/sources.list.d/docker.list
    apt-get -o APT::Update::Error-Mode=any update
    apt-get install --download-only --no-install-recommends -y docker-ce docker-ce-cli containerd.io docker-buildx-plugin docker-compose-plugin
    cp /var/cache/apt/archives/*.deb debs/
    sha256sum debs/*.deb > SHA256SUMS
    ;;
  verify)
    sha256sum -c SHA256SUMS
    sha256sum debs/*.deb | diff - SHA256SUMS
    dpkg -i /kit/debs/*.deb
    apt-get check
    test -z "$(dpkg --audit)"
    docker --version
    dockerd --version
    docker compose version
    containerd --version
    docker buildx version
    ;;
  *) exit 2 ;;
esac
