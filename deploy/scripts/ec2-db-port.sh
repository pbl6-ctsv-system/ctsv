#!/usr/bin/env bash
# Emit only a port override for the private interface of EC2-02.
set -eu
ip=${1:-}
octet='(0|[1-9][0-9]{0,2})'
[[ $ip =~ ^$octet\.$octet\.$octet\.$octet$ ]] || exit 1
IFS=. read -r a b c d <<< "$ip"
(( b <= 255 && c <= 255 && d <= 255 )) || exit 1
(( a == 10 || (a == 172 && b >= 16 && b <= 31) || (a == 192 && b == 168) )) || exit 1
printf 'services: {sqlserver: {ports: ["%s:1433:1433"]}}\n' "$ip"
