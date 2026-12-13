#!/usr/bin/env bash
# Runs the weekly growth loop unattended from a dedicated clone, for cron.
#
# Each attempt updates the clone and, when this month's SEO audit report is missing,
# runs the seo-monthly-audit skill first, so the strategist can plan its fixes. A failed
# audit is logged and does not stop the weekly loop. The attempt then works out the
# latest settled ISO week, and runs the growth-loop skill through the Claude Code CLI only
# when that week's strategist report is missing. It then publishes the week's reports to
# the private reports sheet. Later attempts find the reports and stop without starting
# Claude.
#
# Claude may read Google Drive through the owner's claude.ai Google Drive connector, to
# find the ChatGPT department's weekly summary. Only that connector's read tools are
# allowed; any other connector tool is denied in an unattended run.
#
# The settings come from the top of ~/.bashrc, before its non-interactive guard.
# Logs go to $GROWTH_LOOP_HOME/growth-loop-logs.
set -uo pipefail

run_seo_audit() {
  local report_dir="$1" month status
  month="$(date +%Y-%m)"
  if [[ -f "$report_dir/$month-seo.md" ]]; then
    echo "SEO audit for $month already exists"
    return 0
  fi
  claude -p "Ejecuta la skill seo-monthly-audit para el mes $month. Solo informa: no abras issues, no hagas commit, push, PR ni cambios en el repositorio." \
    --add-dir "$report_dir" \
    --permission-mode acceptEdits \
    --allowedTools "Read" "Write" "Edit" "Glob" "Grep" "Skill" \
      "Bash(python3 tools/seo-audit/audit.py:*)" \
      "Bash(ls:*)" "Bash(date:*)" "Bash(cat:*)" \
    --disallowedTools "Bash(git commit:*)" "Bash(git push:*)" "Bash(gh:*)"
  status=$?
  echo "SEO audit claude exited with $status"
  [[ -f "$report_dir/$month-seo.md" ]] || echo "SEO audit report for $month is missing; the next attempt retries it"
}

main() {
  local runner base logs log report_dir week status
  runner="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
  base="${GROWTH_LOOP_HOME:-$HOME/.local/share/gameometro}"
  logs="$base/growth-loop-logs"
  mkdir -p "$logs"
  log="$logs/$(date +%Y%m%dT%H%M).log"
  exec >>"$log" 2>&1

  export PATH="$HOME/.local/bin:/usr/local/bin:/usr/bin:/bin"
  # shellcheck disable=SC1091
  [[ -f "$HOME/.bashrc" ]] && . "$HOME/.bashrc"
  report_dir="${VISIBILITY_REPORT_DIR:-$base/visibility-report}"

  exec 9>"$base/growth-loop.lock"
  flock -n 9 || { echo "another run is in progress"; return 0; }

  cd "$runner" || return 1
  git pull --ff-only || { echo "git pull failed"; return 1; }

  week="$(python3 -I -c '
import datetime, sys
sys.path.insert(0, "tools/visibility-report")
from collect import latest_complete_week
print(latest_complete_week(datetime.date.today()).label)')" || return 1
  echo "week $week"

  command -v claude >/dev/null || { echo "claude CLI not found"; return 1; }
  run_seo_audit "$report_dir"

  if [[ ! -f "$report_dir/$week-estratega.md" ]]; then
    claude -p "Ejecuta la skill growth-loop para la semana $week. Si falta el informe de visibilidad de esa semana, ejecuta antes la skill visibility-report. Usa la auditoría SEO más reciente al planificar. Conserva los valores que el propietario ya haya puesto en el registro (por ejemplo, los registros de la semana); complétalos, no los sobrescribas. Solo informa: no hagas commit, push, PR ni cambios en el repositorio." \
      --add-dir "$report_dir" \
      --permission-mode acceptEdits \
      --allowedTools "Read" "Write" "Edit" "Glob" "Grep" "Skill" \
        "Bash(python3 tools/visibility-report/collect.py:*)" \
        "Bash(python3 tools/growth-loop/growth_log.py:*)" \
        "Bash(ls:*)" "Bash(date:*)" "Bash(cat:*)" \
        "mcp__claude_ai_Google_Drive__search_files" \
        "mcp__claude_ai_Google_Drive__list_recent_files" \
        "mcp__claude_ai_Google_Drive__get_file_metadata" \
        "mcp__claude_ai_Google_Drive__read_file_content" \
      --disallowedTools "Bash(git commit:*)" "Bash(git push:*)" "Bash(gh:*)"
    status=$?
    echo "claude exited with $status"
    [[ -f "$report_dir/$week-estratega.md" ]] || return "$((status == 0 ? 1 : status))"
  else
    echo "strategist report already exists"
  fi

  python3 tools/growth-loop/growth_log.py report "$week" || { echo "report publication failed"; return 1; }
}

main "$@"
