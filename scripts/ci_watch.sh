#!/usr/bin/env bash
set -euo pipefail

# Watch GitHub Actions for the latest pushed commit (zero hardcoded secrets/usernames).
# Uses `git credential fill` at runtime and pure bash + curl + unzip (no jq/python required).

REMOTE_URL="$(git config --get remote.origin.url || true)"
if [[ -z "${REMOTE_URL}" ]]; then
  echo "CI_ERROR: remote.origin.url not configured"
  exit 1
fi

# Extract owner/repo from https://github.com/OWNER/REPO(.git) or git@github.com:OWNER/REPO(.git)
REPO_PATH="$(printf '%s\n' "${REMOTE_URL}" | sed -E 's#^https?://[^/]+/##; s#^git@[^:]+:##; s#\.git$##')"
if [[ -z "${REPO_PATH}" || "${REPO_PATH}" != */* ]]; then
  echo "CI_ERROR: Could not parse owner/repo from ${REMOTE_URL}"
  exit 1
fi

HEAD_SHA="$(git rev-parse HEAD)"
SHORT_SHA="${HEAD_SHA:0:7}"

# Fetch credential at runtime without printing username or token
CRED_OUTPUT="$(printf 'protocol=https\nhost=github.com\npath=%s.git\n\n' "${REPO_PATH}" | git credential fill 2>/dev/null || true)"
GH_USER="$(printf '%s\n' "${CRED_OUTPUT}" | awk -F= '$1=="username"{print substr($0,10); exit}')"
GH_TOKEN="$(printf '%s\n' "${CRED_OUTPUT}" | awk -F= '$1=="password"{print substr($0,10); exit}')"

AUTH_ARGS=()
if [[ -n "${GH_USER}" && -n "${GH_TOKEN}" ]]; then
  AUTH_ARGS=(-u "${GH_USER}:${GH_TOKEN}")
elif [[ -n "${GH_TOKEN}" ]]; then
  AUTH_ARGS=(-H "Authorization: Bearer ${GH_TOKEN}")
elif [[ -n "${GITHUB_TOKEN:-}" ]]; then
  AUTH_ARGS=(-H "Authorization: Bearer ${GITHUB_TOKEN}")
fi

API_BASE="https://api.github.com/repos/${REPO_PATH}"
MAX_WAIT_SECONDS="${CI_MAX_WAIT_SECONDS:-600}"
POLL_INTERVAL="${CI_POLL_INTERVAL:-12}"
START_TIME="$(date +%s)"

echo "Watching GitHub Actions for ${REPO_PATH} @ ${SHORT_SHA} ..."

extract_json_field() {
  local json="$1"
  local key="$2"
  printf '%s' "${json}" | tr '\n' ' ' | sed -nE "s/.*\"${key}\"[[:space:]]*:[[:space:]]*\"([^\"]*)\".*/\1/p" | head -n1
}

extract_json_number() {
  local json="$1"
  local key="$2"
  printf '%s' "${json}" | tr '\n' ' ' | sed -nE "s/.*\"${key}\"[[:space:]]*:[[:space:]]*([0-9]+).*/\1/p" | head -n1
}

RUN_ID=""
RUN_URL=""

while true; do
  NOW="$(date +%s)"
  ELAPSED=$((NOW - START_TIME))
  if (( ELAPSED > MAX_WAIT_SECONDS )); then
    echo "CI_TIMEOUT after ${ELAPSED}s waiting for commit ${SHORT_SHA}"
    exit 2
  fi

  RESP="$(curl -fsSL \
    "${AUTH_ARGS[@]}" \
    -H "Accept: application/vnd.github+json" \
    -H "X-GitHub-Api-Version: 2022-11-28" \
    "${API_BASE}/actions/runs?head_sha=${HEAD_SHA}&per_page=1" 2>/dev/null || true)"

  if [[ -n "${RESP}" ]]; then
    # Isolate first workflow run object if total_count > 0
    TOTAL_COUNT="$(extract_json_number "${RESP}" "total_count" || true)"
    if [[ -n "${TOTAL_COUNT}" && "${TOTAL_COUNT}" -gt 0 ]]; then
      FIRST_RUN="$(printf '%s' "${RESP}" | tr '\n' ' ' | sed -E 's/.*"workflow_runs"[[:space:]]*:[[:space:]]*\[\s*\{//')"
      RUN_ID="$(printf '%s' "${FIRST_RUN}" | grep -oE '"id"[[:space:]]*:[[:space:]]*[0-9]+' | head -n1 | grep -oE '[0-9]+' || true)"
      STATUS="$(extract_json_field "${FIRST_RUN}" "status" || true)"
      CONCLUSION="$(extract_json_field "${FIRST_RUN}" "conclusion" || true)"
      RUN_URL="$(printf '%s' "${FIRST_RUN}" | grep -oE '"html_url"[[:space:]]*:[[:space:]]*"https://github\.com/[^"]+/actions/runs/[0-9]+"' | head -n1 | sed -E 's/.*"([^"]+)"/\1/' || true)"

      echo "[${ELAPSED}s] run_id=${RUN_ID:-?} status=${STATUS:-unknown} conclusion=${CONCLUSION:-pending}"

      if [[ "${STATUS}" == "completed" ]]; then
        if [[ "${CONCLUSION}" == "success" ]]; then
          echo "CI_SUCCESS: ${RUN_URL}"
          exit 0
        else
          echo "CI_FAILURE: conclusion=${CONCLUSION} url=${RUN_URL}"
          if [[ -n "${RUN_ID}" ]] && command -v unzip >/dev/null 2>&1; then
            TMP_ZIP="$(mktemp -t ci_logs_XXXXXX.zip)"
            TMP_DIR="$(mktemp -d -t ci_logs_XXXXXX)"
            trap 'rm -rf "${TMP_ZIP}" "${TMP_DIR}"' EXIT
            if curl -fsSL \
              "${AUTH_ARGS[@]}" \
              -H "Accept: application/vnd.github+json" \
              -H "X-GitHub-Api-Version: 2022-11-28" \
              "${API_BASE}/actions/runs/${RUN_ID}/logs" \
              -o "${TMP_ZIP}" 2>/dev/null; then
              unzip -qq -o "${TMP_ZIP}" -d "${TMP_DIR}" 2>/dev/null || true
              echo "=== EXTRACTED ERROR LINES ==="
              grep -rnEi "(^|[^a-zA-Z])(error:|e: file:///|FAILURE:|What went wrong:|BUILD FAILED|Execution failed|Exception|cannot find symbol|package .* does not exist|Android resource linking failed|incompatible types)" "${TMP_DIR}" | head -n 120 || true
              echo "=== TAIL OF FAILED LOGS ==="
              for f in "${TMP_DIR}"/*.txt "${TMP_DIR}"/*/*.txt; do
                [[ -f "$f" ]] || continue
                if grep -qiE "(error:|FAILURE:|What went wrong:|BUILD FAILED|Execution failed)" "$f"; then
                  echo "--- $(basename "$f") ---"
                  tail -n 60 "$f"
                fi
              done
            else
              echo "CI_WARN: Could not download logs archive (check auth scope)."
            fi
          fi
          exit 1
        fi
      fi
    else
      echo "[${ELAPSED}s] Waiting for GitHub Actions run to appear for ${SHORT_SHA}..."
    fi
  else
    echo "[${ELAPSED}s] Waiting for GitHub API response..."
  fi

  sleep "${POLL_INTERVAL}"
done
