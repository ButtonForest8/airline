#!/bin/bash
# Builds or renders airplanes without slowing the Mac down: processor only (never the graphics chip, which the screen
# and the Claude app share), one Blender at a time, half the cores and the lowest priority.
# render.sh <outdir> <draft|final|web> <shot,shot,...|none> <variant>...     THREADS=2 is gentler still
O=$1 M=$2 SH=$3; shift 3; mkdir -p "$O"; unset GPU
for V in "$@"; do
    nice -n 19 taskpolicy -d throttle /Applications/Blender.app/Contents/MacOS/Blender -b --factory-startup -t "${THREADS:-4}" \
        -P "$(dirname "$0")/build_airliner.py" -- "$V" "$O" "$M" "$SH" > "$O/$V.log" 2>&1
    echo "$V $(grep -E '^DIM|Error|line [0-9]' "$O/$V.log")"
done
