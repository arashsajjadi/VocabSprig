#!/usr/bin/env bash
# Rebuild GOPT's input features with Kaldi in Docker:  run.sh M13_DIR SPEECHOCEAN762_DIR WORK_DIR
# M13_DIR holds the unpacked chain, extractor and lm archives of https://kaldi-asr.org/models/m13.
set -euo pipefail
[ $# -eq 3 ] || { echo "usage: $0 M13_DIR SPEECHOCEAN762_DIR WORK_DIR" >&2; exit 2; }
m13=$(realpath "$1") corpus=$(realpath "$2") work=$(realpath -m "$3")
here=$(dirname "$(realpath "$0")")
image=kaldiasr/kaldi@sha256:335fa60ff1b70d5145dfea83bb6e4cd7b9b8e40bfbf11b8688cd04b358f952f2
commit=d6198906fbb0  # Kaldi, February 2021: the recipe and compute-gop of that time.
base=https://raw.githubusercontent.com/kaldi-asr/kaldi/$commit

recipe=$work/recipe
mkdir -p "$recipe/local"
curl -sSf -o "$recipe/compute-gop.cc" "$base/src/bin/compute-gop.cc"
curl -sSf -o "$recipe/run.sh" "$base/egs/gop_speechocean762/s5/run.sh"
for f in data_prep.sh download_and_untar.sh prepare_dict.sh remove_phone_markers.pl utils.py check_dependencies.sh; do
  curl -sSf -o "$recipe/local/$f" "$base/egs/gop_speechocean762/s5/local/$f"
done
chmod +x "$recipe/local/"*.sh "$recipe/local/"*.pl
cp "$here/run-gop.sh" "$here/Makefile" "$recipe/"

mkdir -p "$work/kaldi"
docker run --rm --network none --user "$(id -u):$(id -g)" -e HOME=/work \
  -v "$m13:/m13:ro" -v "$corpus:/data/speechocean762:ro" -v "$recipe:/recipe:ro" -v "$work/kaldi:/work" \
  "$image" bash /recipe/run-gop.sh
