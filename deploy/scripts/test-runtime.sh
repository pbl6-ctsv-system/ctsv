#!/usr/bin/env bash
set -eu
cd "$(dirname "$0")"
dir=$(mktemp -d)
trap 'rm -f "$dir"/*; rmdir "$dir"' EXIT
expect_rejection() {
    if bash check-runtime.sh "$1" "$dir" 2>/dev/null; then
        echo "Unexpected acceptance: $1" >&2
        exit 1
    fi
}
for file in jwt-private.pem jwt-public.pem sql-trust.p12 sqlserver.key sqlserver.crt sql-ca.crt; do
    echo fixture > "$dir/$file"
done
printf 'SPRING_DATASOURCE_USERNAME=fixture\nSPRING_DATASOURCE_PASSWORD=fixture\n' > "$dir/ctsv.env"
expect_rejection app
echo CTSV_SQL_TRUST_PASSWORD=fixture >> "$dir/ctsv.env"
printf 'ACCEPT_EULA=Y\nMSSQL_SA_PASSWORD=fixture\n' > "$dir/sqlserver.env"
bash check-runtime.sh standalone "$dir"
bash check-runtime.sh app "$dir"
bash check-runtime.sh db "$dir"
echo CTSV_SYNC_SERVICEKEY=fixture >> "$dir/sqlserver.env"
expect_rejection db
printf 'ACCEPT_EULA=Y\nMSSQL_SA_PASSWORD=fixture\n' > "$dir/sqlserver.env"
for file in sis-trust.p12 daotao-api.key daotao-api.crt; do echo fixture > "$dir/$file"; done
sed 's/^CTSV_SQL_TRUST_PASSWORD=/SQL_TRUST_PASSWORD=/' "$dir/ctsv.env" > "$dir/daotao.env"
echo SIS_CT26_SERVICEKEYS_CTSV=fixture >> "$dir/daotao.env"
echo CTSV_SYNC_SERVICEKEY=fixture > "$dir/sync.env"
echo CTSV_SYNC_EXPECTEDINSTANCE=default@sqlserver >> "$dir/sync.env"
echo CTSV_SYNC_TRUSTPASSWORD=fixture >> "$dir/sync.env"
expect_rejection integration
echo SIS_CT26_SERVICERESOURCES_CTSV=fixture >> "$dir/daotao.env"
echo CTSV_SYNC_SERVICEKEY=fixture > "$dir/sync.env"
expect_rejection integration
echo CTSV_SYNC_EXPECTEDINSTANCE=default@sqlserver >> "$dir/sync.env"
echo CTSV_SYNC_TRUSTPASSWORD=fixture >> "$dir/sync.env"
bash check-runtime.sh integration "$dir"
sed -i '/CTSV_SYNC_TRUSTPASSWORD/d' "$dir/sync.env"
expect_rejection integration
printf 'CTSV_SYNC_SERVICEKEY=mismatch\nCTSV_SYNC_EXPECTEDINSTANCE=default@sqlserver\nCTSV_SYNC_TRUSTPASSWORD=fixture\n' > "$dir/sync.env"
expect_rejection integration
printf 'CTSV_SYNC_SERVICEKEY=fixture\nCTSV_SYNC_EXPECTEDINSTANCE=default@sqlserver\nCTSV_SYNC_TRUSTPASSWORD=fixture\n' > "$dir/sync.env"
expect_rejection standalone
echo MSSQL_SA_PASSWORD=fixture >> "$dir/sync.env"
expect_rejection integration
printf 'CTSV_SYNC_SERVICEKEY=fixture\nCTSV_SYNC_EXPECTEDINSTANCE=default@sqlserver\nCTSV_SYNC_TRUSTPASSWORD=fixture\n' > "$dir/sync.env"
echo CTSV_SYNC_SERVICEKEY= >> "$dir/sync.env"
expect_rejection integration
rm "$dir/sync.env" "$dir/daotao.env" "$dir/sis-trust.p12" "$dir/daotao-api.key" "$dir/daotao-api.crt"
printf 'ACCEPT_EULA=Y\nMSSQL_SA_PASSWORD=\n' > "$dir/sqlserver.env"
expect_rejection db
echo CTSV_SYNC_SERVICEKEY=fixture >> "$dir/ctsv.env"
expect_rejection app
echo 'Runtime input checks passed (15 cases).'
