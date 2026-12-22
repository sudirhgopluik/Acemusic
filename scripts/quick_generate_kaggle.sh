#!/usr/bin/env bash
# Quick helper to push an ACE-Music V1 Flash song job directly using official kaggle-cli.
# Usage:
#   ./scripts/quick_generate_kaggle.sh "Sunset Synthwave" "Retrowave synthwave, analog bass, 118 BPM" 60 mp3

set -euo pipefail

TITLE="${1:-ACE Music Flash Demo}"
DESCRIPTION="${2:-Warm lo-fi hip hop instrumental, dusty Rhodes piano, mellow drums, 84 BPM}"
DURATION="${3:-60}"
FORMAT="${4:-mp3}"
ACCELERATOR="${5:-NvidiaTeslaT4}"

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"

if ! command -v kaggle >/dev/null 2>&1; then
  echo "Error: kaggle CLI tidak ditemukan. Install dengan:"
  echo "  pip install git+https://github.com/Kaggle/kaggle-cli.git"
  exit 1
fi

PYTHONPATH="$ROOT_DIR/backend" python3 - <<PY
from app.kaggle_cli_runner import KaggleCliRunner
from app.models import SongGenerationRequest

req = SongGenerationRequest(
    title=${TITLE@Q},
    description=${DESCRIPTION@Q},
    duration=int(${DURATION@Q}),
    audio_format=${FORMAT@Q},
    accelerator=${ACCELERATOR@Q},
)
runner = KaggleCliRunner()
res = runner.submit_song_job(req)
print(f"Kernel Ref : {res.kernel_ref}")
print(f"Kernel URL : {res.kernel_url}")
print(f"Status     : {res.status}")
print(f"CLI Output : {res.cli_output}")
PY
