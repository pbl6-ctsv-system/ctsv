#!/usr/bin/env bash
# Run on one Linux host only. No cloud API, push, pull or schema operations.
set -euo pipefail
fail(){ echo "D9: $1" >&2; exit 1; }
[[ $# == 3 || ( $# == 4 && $4 =~ ^(snapshot|tunnel)$ ) ]] || fail 'expected app|db check|config|start|stop|status|rollback runtime-directory [snapshot|tunnel]'
mode=${4:-demo}
role=$1
action=$2
root=$(cd "$3" && pwd -P)
cd "$(dirname "$0")/.."
[[ $role == app || $role == db ]] || fail 'unknown role'
case "$action" in check|config|start|status|stop) ;; rollback) [[ $role == app ]] || fail 'no SQL rollback' ;; *) fail 'unknown action';; esac
bash scripts/check-runtime.sh "$role" "$root"
get(){
  awk -v name="$1" 'index($0,name "=")==1 {n++; value=substr($0,length(name)+2)}
    END{if(n!=1 || value=="") exit 1; print value}' "$2"
}
release="$root/release.env"
keys='DB_PRIVATE_IP'
if [[ $role == app ]]; then
  keys+='|WEB_HOST|CTSV_IMAGE|WEB_IMAGE'
  [[ ! -e $root/sqlserver.env && ! -e $root/sqlserver.key ]] || fail 'DB credentials on app host'
  [[ $(get SPRING_DATASOURCE_USERNAME "$root/ctsv.env") == ctsv_runtime ]] || fail 'runtime login'
  if grep -Evq '^(SPRING_DATASOURCE_(USERNAME|PASSWORD)|CTSV_SQL_TRUST_PASSWORD)=|^#|^$' "$root/ctsv.env"; then
    fail 'unexpected application setting'
  fi
else
  [[ ! -e $root/ctsv.env && ! -e $root/jwt-private.pem ]] || fail 'app credentials on DB host'
  [[ $(get ACCEPT_EULA "$root/sqlserver.env") == Y ]] || fail 'check SQL license approval'
fi
if [[ $role == app && ( $action == rollback || -e $root/rollback.active ) ]]; then
  release="$root/previous.env"
  for name in WEB_HOST DB_PRIVATE_IP; do
    [[ $(get "$name" "$release") == "$(get "$name" "$root/release.env")" ]] || fail 'rollback changes endpoint'
  done
fi
[[ -s $release ]] || fail 'missing release file'
if grep -Evq "^($keys)=[^[:space:]]+$" "$release"; then fail 'unexpected release field'; fi
ip=$(get DB_PRIVATE_IP "$release")
bash scripts/ec2-db-port.sh "$ip" >/dev/null || fail 'expected a private IPv4'
args=("RUNTIME_ROOT=$root" "DB_PRIVATE_IP=$ip")
overlays=(-f "compose.aws-$role.yaml")
if [[ $role == app ]]; then
  host=$(get WEB_HOST "$release")
  if [[ $mode == tunnel ]]; then
    [[ $host == localhost ]] || fail 'expected localhost for SSH'
  else
    [[ ${#host} -le 253 && $host =~ ^([a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?\.)+[a-z]{2,63}$ ]] || fail 'expected DNS name'
    case "$host" in *.local|*.localhost|*.arpa|*.invalid|*.internal|*.test|*.example) fail 'local DNS suffix';; esac
    [[ ! $host =~ (^|\.)example\.(com|org|net)$ ]] || fail 'reserved example domain'
  fi
  api=$(get CTSV_IMAGE "$release")
  web=$(get WEB_IMAGE "$release")
  for ref in "$api" "$web"; do
    [[ $ref =~ ^ghcr\.io/[a-z0-9][a-z0-9-]*/[a-z0-9][a-z0-9._-]*@sha256:[a-f0-9]{64}$ ]] || fail 'expected pinned GHCR image'
  done
  [[ $api != "$web" ]] || fail 'duplicate application image'
  args+=("WEB_HOST=$host" "WEB_IMAGE=$web" "CTSV_IMAGE=$api" SQL_HOST=sqlserver)
  if [[ $mode != demo ]]; then
    [[ $api == ghcr.io/pbl6-ctsv-system/ctsv-api@* && $web == ghcr.io/pbl6-ctsv-system/ctsv-web@* ]] || fail 'unexpected snapshot registry'
    [[ ${api##*@} != "${web##*@}" ]] || fail 'identical snapshot digests'
    project=ctsv-snapshot-app
    overlays=(-f compose.aws-snapshot.yaml)
    if [[ $mode == tunnel ]]; then
      project=ctsv-tunnel-app
      overlays+=(-f compose.tunnel.yaml)
      host=localhost:9543
    fi
    args+=("AUTH_ISSUER=https://$host" SOURCE_CODE=DEV-SIS-SYNC)
  else
    project=ctsv-aws-demo
    args+=(AUTH_ISSUER=https://issuer.ctsv.home.arpa SOURCE_CODE=SIMULATED)
  fi
else
  project=ctsv-aws-db
  if [[ $mode != demo ]]; then project=ctsv-snapshot-db; fi
  sql=$(get SQL_IMAGE .env.example | tr -d '\r')
  [[ $sql =~ ^mcr\.microsoft\.com/mssql/server@sha256:[a-f0-9]{64}$ ]] || fail 'SQL digest'
  args+=("SQL_IMAGE=$sql")
fi
if [[ $action == check ]]; then echo "D9 $role input syntax OK"; exit 0; fi
[[ -S /var/run/docker.sock ]] || fail 'local Linux socket required'
compose(){
  env -i PATH="$PATH" DEPLOY_PROJECT="$project" "${args[@]}" docker --host unix:///var/run/docker.sock compose \
    --env-file /dev/null -p "$project" -f "compose.$role.yaml" "${overlays[@]}" "$@"
}
compose config -q
case "$action" in
  config) compose config --services ;;
  status) compose ps -a ;;
  stop) [[ $role == app ]] || fail 'use SQL SHUTDOWN per runbook'; compose stop ctsv-web ctsv-api ;;
  start|rollback)
    # Never create empty state volumes during release or rollback.
    volumes=(sql-data)
    if [[ $role == app ]]; then
      volumes=(drl-state hocbong-state mghp-state caddy-data caddy-config)
      if [[ $mode == demo ]]; then volumes+=(demo-files); fi
    fi
    for v in "${volumes[@]}"; do
      docker --host unix:///var/run/docker.sock volume inspect "${project}_$v" >/dev/null || fail 'stage data before starting'
    done
    if [[ $action == rollback ]]; then
      # Keep subsequent starts on previous.env, including after a failed restart.
      touch "$root/rollback.active"
    fi
    compose up -d --wait --wait-timeout 180 --no-build --pull never
    compose ps
    ;;
esac
