#!/usr/bin/env bash
# Validate raw environment files without sourcing them or printing values.
set -eu
mode=${1:?mode required}
cd "${2:?runtime directory required}"
require_files() {
    for path in "$@"; do
        [[ -f $path && -r $path && -s $path ]] || { echo "Missing or empty $path" >&2; exit 1; }
    done
}
require_setting() {
    awk -v name="$2" '
        index($0, name "=") == 1 { count++; value = substr($0, length(name)+2) }
        END { exit !(count == 1 && value ~ /[^[:space:]]/) }
    ' "$1" || { echo "Missing, duplicate or empty $2 in $1" >&2; exit 1; }
}
check_names() {
    awk -F= -v allowed="^($2)$" '
        /^[[:space:]]*(#|$)/ { next }
        NF < 2 || $1 !~ allowed || seen[$1]++ { exit 1 }
    ' "$1" || { echo "Unexpected or duplicate setting in $1" >&2; exit 1; }
}
provider=daotao.env
if [[ $mode == d4 ]]; then
    mode=integration
    provider=provider-d4.env
fi
case "$mode" in
    app|db|standalone|integration) ;;
    *) exit 1 ;;
esac
if [[ $mode != integration ]]; then
    for file in sync.env daotao.env provider-d4.env sis-trust.p12 daotao-api.key daotao-api.crt; do
        [[ ! -e $file ]] || { echo "Unexpected source file: $file" >&2; exit 1; }
    done
fi
if [[ $mode != app ]]; then
    require_files sqlserver.env sql-ca.crt sqlserver.crt sqlserver.key
    check_names sqlserver.env 'ACCEPT_EULA|MSSQL_SA_PASSWORD'
    require_setting sqlserver.env MSSQL_SA_PASSWORD
    require_setting sqlserver.env ACCEPT_EULA
fi
if [[ $mode != db ]]; then
    require_files ctsv.env jwt-private.pem jwt-public.pem sql-trust.p12
    check_names ctsv.env 'CTSV_SQL_TRUST_PASSWORD|SPRING_DATASOURCE_(USERNAME|PASSWORD)|CLOUDINARY_(CLOUD_NAME|API_KEY|API_SECRET|FOLDER|FOLDER_MODE)|CA_DUT_(URL|CLIENT_ID|CLIENT_SECRET)'
    require_setting ctsv.env SPRING_DATASOURCE_USERNAME
    require_setting ctsv.env SPRING_DATASOURCE_PASSWORD
    require_setting ctsv.env CTSV_SQL_TRUST_PASSWORD
fi
if [[ $mode == integration ]]; then
    require_files sync.env sis-trust.p12 "$provider" daotao-api.crt daotao-api.key
    check_names sync.env 'CTSV_SYNC_(SERVICEKEY|TRUSTPASSWORD|EXPECTEDINSTANCE)'
    check_names "$provider" 'SQL_TRUST_PASSWORD|SPRING_DATASOURCE_(USERNAME|PASSWORD)|SIS_CT26_(SERVICEKEYS|SERVICERESOURCES)_CTSV'
    require_setting sync.env CTSV_SYNC_EXPECTEDINSTANCE
    require_setting sync.env CTSV_SYNC_SERVICEKEY
    require_setting sync.env CTSV_SYNC_TRUSTPASSWORD
    grep -qx 'CTSV_SYNC_EXPECTEDINSTANCE=default@sqlserver' sync.env || exit 1
    require_setting "$provider" SIS_CT26_SERVICEKEYS_CTSV
    require_setting "$provider" SIS_CT26_SERVICERESOURCES_CTSV
    awk '
        /^CTSV_SYNC_SERVICEKEY=/ { sub(/^[^=]*=/,""); client=$0 }
        /^SIS_CT26_SERVICEKEYS_CTSV=/ { sub(/^[^=]*=/,""); provider=$0 }
        END { exit !(("x" client) == ("x" provider)) }
    ' sync.env "$provider" || { echo 'Service key mismatch' >&2; exit 1; }
    require_setting "$provider" SPRING_DATASOURCE_USERNAME
    require_setting "$provider" SPRING_DATASOURCE_PASSWORD
    require_setting "$provider" SQL_TRUST_PASSWORD
fi
