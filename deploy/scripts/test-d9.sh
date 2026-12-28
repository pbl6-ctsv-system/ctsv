#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
root=$(mktemp -d)
trap 'rm -f "$root"/*; rmdir "$root"' EXIT
sha=$(printf '%064d' 1)
app() {
  printf '%s\n' 'SPRING_DATASOURCE_USERNAME=ctsv_runtime' 'SPRING_DATASOURCE_PASSWORD=fixture' 'CTSV_SQL_TRUST_PASSWORD=fixture' > "$root/ctsv.env"
  for file in jwt-private.pem jwt-public.pem sql-trust.p12; do echo fixture > "$root/$file"; done
  printf '%s\n' 'DB_PRIVATE_IP=10.20.1.7' 'WEB_HOST=ctsv.school.edu.vn' "CTSV_IMAGE=ghcr.io/group/api@sha256:$sha" "WEB_IMAGE=ghcr.io/group/web@sha256:$sha" > "$root/release.env"
}
reject(){
  if bash d9.sh "$1" check "$root" >/dev/null 2>&1; then echo 'Unsafe input accepted'; exit 1; fi
}
app
bash d9.sh app check "$root"
if bash d9.sh app check "$root" snapshot >/dev/null 2>&1; then exit 1; fi
sed -i 's|group/api|pbl6-ctsv-system/ctsv-api|;s|group/web|pbl6-ctsv-system/ctsv-web|' "$root/release.env"
if bash d9.sh app check "$root" snapshot >/dev/null 2>&1; then exit 1; fi
sed -i '/^WEB_IMAGE=/s/1$/2/' "$root/release.env"
bash d9.sh app check "$root" snapshot
if bash d9.sh app check "$root" tunnel >/dev/null 2>&1; then exit 1; fi
sed -i 's/^WEB_HOST=.*/WEB_HOST=localhost/' "$root/release.env"
bash d9.sh app check "$root" tunnel
if bash d9.sh app check "$root" snapshot >/dev/null 2>&1; then exit 1; fi
sed -i 's/^WEB_HOST=.*/WEB_HOST=ctsv.school.edu.vn/' "$root/release.env"
if bash d9.sh app check "$root" typo >/dev/null 2>&1; then exit 1; fi
sed -i 's|ctsv-web@|ctsv-api@|' "$root/release.env"
if bash d9.sh app check "$root" snapshot >/dev/null 2>&1; then exit 1; fi
for bad in 'WEB_HOST=demo.example.org' 'WEB_HOST=example.net' 'WEB_HOST=ctsv.home.arpa' 'WEB_HOST=https://example.org' 'WEB_HOST=example.org;id' 'DB_PRIVATE_IP=0.0.0.0' 'DB_PRIVATE_IP=10.20.1.256' 'CTSV_IMAGE=ghcr.io/group/api:latest' 'WEB_IMAGE=docker.io/unsafe/web:tag'; do
  app
  sed -i "/^${bad%%=*}=/d" "$root/release.env"
  echo "$bad" >> "$root/release.env"
  reject app
done
app
cp "$root/release.env" "$root/previous.env"
touch "$root/rollback.active"
echo CTSV_IMAGE=duplicate >> "$root/release.env"
bash d9.sh app check "$root"
echo WEB_IMAGE=duplicate >> "$root/previous.env"
reject app
rm "$root/rollback.active" "$root/previous.env"
app
echo SOURCE_CODE=OTHER >> "$root/release.env"
reject app
app
echo CA_DUT_CLIENT_SECRET=fixture >> "$root/ctsv.env"
reject app
app
echo CTSV_SYNC_ENABLED=true >> "$root/ctsv.env"
reject app
app
touch "$root/sync.env"
reject app
rm -f "$root"/*
echo DB_PRIVATE_IP=192.168.1.2 > "$root/release.env"
for file in sqlserver.key sqlserver.crt sql-ca.crt; do echo fixture > "$root/$file"; done
printf 'ACCEPT_EULA=Y\nMSSQL_SA_PASSWORD=fixture\n' > "$root/sqlserver.env"
bash d9.sh db check "$root"
bash d9.sh db check "$root" snapshot
bash d9.sh db check "$root" tunnel
echo DB_PRIVATE_IP=10.0.0.2 >> "$root/release.env"
reject db
echo 'D9 and snapshot input tests passed'
