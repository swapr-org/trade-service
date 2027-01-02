#!/usr/bin/env bash
set -uo pipefail

: "${IMAGE:?}"

SUFFIX=${GITHUB_RUN_ID:-local}
NET="trade-service-boot-${SUFFIX}"
PG="trade-service-boot-pg-${SUFFIX}"
APP="trade-service-boot-app-${SUFFIX}"
HOST_PORT=18083
DB_LIMIT_SECONDS=120
APP_LIMIT_SECONDS=120
HEALTH_TIMEOUT_SECONDS=10
DELETE_TIMEOUT_SECONDS=30
INTERNAL_TOKEN=boot-check-token

cleanup() {
  docker rm -f "$APP" "$PG" >/dev/null 2>&1
  docker network rm "$NET" >/dev/null 2>&1
}
trap cleanup EXIT

docker network create "$NET" >/dev/null || exit 1
docker run -d --name "$PG" --network "$NET" \
  -e POSTGRES_DB=trade_service -e POSTGRES_USER=trade_service -e POSTGRES_PASSWORD=trade_service \
  postgis/postgis:17-3.6 >/dev/null || exit 1

db_ready=""
for _ in $(seq 1 "$DB_LIMIT_SECONDS"); do
  if docker exec "$PG" pg_isready -h 127.0.0.1 -U trade_service -d trade_service >/dev/null 2>&1; then
    db_ready=yes
    break
  fi
  if [ "$(docker inspect -f '{{.State.Running}}' "$PG")" != "true" ]; then
    break
  fi
  sleep 1
done

if [ -z "$db_ready" ]; then
  echo "::group::database log"
  docker logs "$PG" 2>&1
  echo "::endgroup::"
  echo "::error::database exited or was not ready within ${DB_LIMIT_SECONDS}s"
  exit 1
fi

app_log() {
  echo "::group::application log"
  docker logs "$APP" 2>&1
  echo "::endgroup::"
}

start_app() {
  local profile=$1 verdict="" logs health
  docker run -d --name "$APP" --network "$NET" -p "${HOST_PORT}:8080" \
    -e SPRING_PROFILES_ACTIVE="$profile" \
    -e DATABASE_URL="jdbc:postgresql://${PG}:5432/trade_service" \
    -e DATABASE_USERNAME=trade_service -e DATABASE_PASSWORD=trade_service \
    -e SUPABASE_URL=https://example.supabase.co \
    -e INTERNAL_TOKEN="$INTERNAL_TOKEN" -e CORS_ALLOWED_ORIGINS=http://localhost:5173 \
    "$IMAGE" >/dev/null || exit 1

  for _ in $(seq 1 "$APP_LIMIT_SECONDS"); do
    logs=$(docker logs "$APP" 2>&1)
    if grep -q 'Application run failed' <<<"$logs" || [ "$(docker inspect -f '{{.State.Running}}' "$APP")" != "true" ]; then
      verdict=RED
      break
    fi
    if grep -q 'Started TradeServiceApplication' <<<"$logs"; then
      verdict=GREEN
      break
    fi
    sleep 1
  done

  if [ "$verdict" = GREEN ]; then
    if health=$(curl -sSf --max-time "$HEALTH_TIMEOUT_SECONDS" "http://localhost:${HOST_PORT}/actuator/health"); then
      echo "health: ${health}"
      jq -e '.status == "UP"' >/dev/null <<<"$health" || verdict=RED
    else
      verdict=RED
    fi
  fi

  if [ "$verdict" != GREEN ]; then
    app_log
    echo "::error::native boot check failed under ${profile}: ${verdict:-timed out after ${APP_LIMIT_SECONDS}s}"
    exit 1
  fi
}

expect_deletion_status() {
  local profile=$1 expected=$2 status
  status=$(curl -sS -o /dev/null -w '%{http_code}' --max-time "$DELETE_TIMEOUT_SECONDS" -X DELETE \
    -H "X-Internal-Token: ${INTERNAL_TOKEN}" \
    "http://localhost:${HOST_PORT}/internal/v1/users/$(cat /proc/sys/kernel/random/uuid)/offers")
  if [ "$status" != "$expected" ]; then
    app_log
    echo "::error::native boot check failed under ${profile}: deletion returned ${status}, expected ${expected}"
    exit 1
  fi
}

start_app qa
expect_deletion_status qa 204
docker rm -f "$APP" >/dev/null || exit 1
start_app prod
expect_deletion_status prod 404

echo "native boot check passed"
