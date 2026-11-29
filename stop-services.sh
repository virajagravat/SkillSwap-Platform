#!/usr/bin/env bash

# ------------------------------------------------------------
# stop-services.sh – Stop SkillSwap Platform microservices
# Usage:
#   ./stop-services.sh                  # Stop all services
#   ./stop-services.sh review-service   # Stop specific service(s) by name
# ------------------------------------------------------------

set -u

services=(
  "review-service|8092|com.backend.review_service.ReviewServiceApplication"
  "session-service|8091|com.backend.session_service.SessionServiceApplication"
  "skill-swap-request-service|8090|com.backend.skill_swap_request_service.SkillSwapRequestServiceApplication"
  "browse-skill-service|8089|com.backend.browse_skill_service.BrowseSkillServiceApplication"
  "profile-service|8087|com.backend.profile_service.ProfileServiceApplication"
  "auth-service|8085|com.backend.auth_service.AuthServiceApplication"
  "api-gateway|8086|com.backend.api_gateway.ApiGatewayApplication"
  "service-registry|8761|com.backend.service_registry.ServiceRegistryApplication"
)

find_pids_by_class() {
  local main_class=$1
  if command -v jps >/dev/null 2>&1; then
    jps -l 2>/dev/null | awk -v cls="$main_class" '$2 == cls { print $1 }' | tr -d '\r'
  fi
}

find_pids_by_port() {
  local port=$1
  if command -v netstat >/dev/null 2>&1; then
    netstat -ano 2>/dev/null | awk -v p=":$port" '
      $1 ~ /^TCP/ && $2 ~ p"$" && $4 == "LISTENING" { print $NF }
    ' | tr -d '\r' | sort -u
  elif command -v lsof >/dev/null 2>&1; then
    lsof -tiTCP:"$port" -sTCP:LISTEN 2>/dev/null
  fi
}

kill_pid() {
  local pid=$1
  if [[ -z "$pid" || "$pid" == "0" ]]; then
    return 1
  fi

  if command -v taskkill >/dev/null 2>&1; then
    taskkill //PID "$pid" //T //F >/dev/null 2>&1
  else
    kill "$pid" >/dev/null 2>&1 || true
    sleep 1
    kill -0 "$pid" >/dev/null 2>&1 && kill -9 "$pid" >/dev/null 2>&1 || true
  fi
}

stop_service() {
  local name=$1
  local port=$2
  local main_class=$3
  local pids=()
  local pid

  while IFS= read -r pid; do
    [[ -n "$pid" ]] && pids+=("$pid")
  done < <(
    {
      find_pids_by_class "$main_class"
      find_pids_by_port "$port"
    } | sort -u
  )

  if [[ ${#pids[@]} -eq 0 ]]; then
    echo "[SKIP]    $name (port $port) - not running"
    return
  fi

  local stopped_any=false
  for pid in "${pids[@]}"; do
    if kill_pid "$pid"; then
      stopped_any=true
    fi
  done

  if [[ "$stopped_any" == true ]]; then
    echo "[STOPPED] $name (port $port, pids: ${pids[*]})"
  else
    echo "[WARN]    $name (port $port) - could not stop pids: ${pids[*]}"
  fi
}

should_stop() {
  local name=$1
  if [[ $# -eq 1 ]]; then
    return 0
  fi
  shift
  local target
  for target in "$@"; do
    if [[ "$target" == "$name" ]]; then
      return 0
    fi
  done
  return 1
}

if [[ $# -gt 0 ]]; then
  for target in "$@"; do
    known=false
    for entry in "${services[@]}"; do
      IFS='|' read -r name port main_class <<< "$entry"
      if [[ "$target" == "$name" ]]; then
        known=true
        break
      fi
    done
    if [[ "$known" == false ]]; then
      echo "[WARN] Unknown service name: $target"
    fi
  done
fi

echo "=========================================="
echo " Stopping SkillSwap Platform Services"
echo "=========================================="

for entry in "${services[@]}"; do
  IFS='|' read -r name port main_class <<< "$entry"
  if should_stop "$name" "$@"; then
    stop_service "$name" "$port" "$main_class"
  fi
done

echo ""
echo "=========================================="
echo " Done."
echo "=========================================="
