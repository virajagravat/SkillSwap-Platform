#!/usr/bin/env bash

# ------------------------------------------------------------
# start-services.sh – Start SkillSwap Platform microservices
# Usage:
#   ./start-services.sh                  # Start all services
#   ./start-services.sh review-service   # Start specific service(s) by name
# ------------------------------------------------------------

set -u

services=(
  "service-registry|backend/service-registry|service-registry.log|8761"
  "api-gateway|backend/api-gateway|api-gateway.log|8086"
  "auth-service|backend/auth-service|auth-service.log|8085"
  "profile-service|backend/profile-service|profile-service.log|8087"
  "browse-skill-service|backend/browse-skill-service|browse-skill-service.log|8089"
  "skill-swap-request-service|backend/skill-swap-request-service|skill-swap-request-service.log|8090"
  "session-service|backend/session-service|session-service.log|8091"
  "review-service|backend/review-service|review-service.log|8092"
)

start_service() {
  local name=$1
  local dir=$2
  local log=$3

  echo ""
  echo "Starting $name..."

  if [[ ! -d "$dir" ]]; then
    echo "[WARN] Directory $dir not found - skipping $name"
    return
  fi

  if [[ ! -f "$dir/mvnw" ]]; then
    echo "[WARN] mvnw not found in $dir - skipping $name"
    return
  fi

  chmod +x "$dir/mvnw" 2>/dev/null || true

  (
    cd "$dir"
    ./mvnw spring-boot:run > "../../$log" 2>&1
  ) &

  echo "$name started in background."
}

# ------------------------------------------------------------
# Filter requested services (all if no arguments given)
# ------------------------------------------------------------

selected_services=()

if [[ $# -eq 0 ]]; then
  selected_services=("${services[@]}")
else
  for target in "$@"; do
    known=false
    for entry in "${services[@]}"; do
      IFS='|' read -r name dir log port <<< "$entry"
      if [[ "$target" == "$name" ]]; then
        known=true
        break
      fi
    done
    if [[ "$known" == false ]]; then
      echo "[WARN] Unknown service name: $target"
    fi
  done

  for entry in "${services[@]}"; do
    IFS='|' read -r name dir log port <<< "$entry"
    for target in "$@"; do
      if [[ "$target" == "$name" ]]; then
        selected_services+=("$entry")
        break
      fi
    done
  done
fi

if [[ ${#selected_services[@]} -eq 0 ]]; then
  echo "No valid services specified. Exiting."
  exit 1
fi

# ------------------------------------------------------------
# Start services
# ------------------------------------------------------------

echo "=========================================="
echo " Starting SkillSwap Platform Services"
echo "=========================================="

launched_count=0
total_selected=${#selected_services[@]}

for entry in "${selected_services[@]}"; do
  IFS='|' read -r name dir log port <<< "$entry"

  start_service "$name" "$dir" "$log"
  launched_count=$((launched_count + 1))

  # Give service some time before starting next one
  if (( launched_count < total_selected )); then
    sleep 5
  fi
done

# ------------------------------------------------------------
# Port check & smart polling
# ------------------------------------------------------------

port_is_open() {
  local port=$1

  if command -v nc >/dev/null 2>&1; then
    nc -z localhost "$port" >/dev/null 2>&1
  else
    (echo > /dev/tcp/localhost/$port) >/dev/null 2>&1
  fi
}

echo ""
echo "Waiting for services to start (polling up to 90s)..."

max_wait_seconds=90
poll_interval=3
elapsed=0

while (( elapsed < max_wait_seconds )); do
  all_up=true
  for entry in "${selected_services[@]}"; do
    IFS='|' read -r name dir log port <<< "$entry"
    if [[ -d "$dir" && -f "$dir/mvnw" ]] && ! port_is_open "$port"; then
      all_up=false
      break
    fi
  done

  if [[ "$all_up" == true ]]; then
    break
  fi

  sleep "$poll_interval"
  elapsed=$((elapsed + poll_interval))
done

# ------------------------------------------------------------
# Health summary
# ------------------------------------------------------------

echo ""
echo "=========================================="
echo " Service Health Summary"
echo "=========================================="

for entry in "${selected_services[@]}"; do
  IFS='|' read -r name dir log port <<< "$entry"

  if port_is_open "$port"; then
    echo "[OK]   $name -> http://localhost:$port"
  else
    echo "[FAIL] $name -> port $port"
    echo "       Check: $log"
  fi
done

echo ""
echo "=========================================="
echo " All services have been launched."
echo " Logs are available in the project root."
echo "=========================================="