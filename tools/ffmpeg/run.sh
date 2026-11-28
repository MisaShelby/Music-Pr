#!/usr/bin/env bash
# From the repository root: builds the image once, then FFmpeg for both ABIs.
set -euo pipefail
docker build -t musiquepr-ffmpeg tools/ffmpeg
MSYS_NO_PATHCONV=1 docker run --rm -v "$(pwd -W 2>/dev/null || pwd):/work" musiquepr-ffmpeg bash /work/tools/ffmpeg/build.sh
