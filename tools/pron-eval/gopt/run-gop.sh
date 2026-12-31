#!/usr/bin/env bash
# GOP features for SpeechOcean762 as the GOPT authors made them: the 2021 Kaldi gop_speechocean762 recipe with
# the public LibriSpeech chain model (kaldi-asr.org/models/m13). Run by run.sh inside the Kaldi image, with
# /m13 and /data/speechocean762 read-only, /recipe holding this script and the 2021 recipe files, and /work.
set -euo pipefail
K=/opt/kaldi
S5=/work/egs/gop_speechocean762/s5

mkdir -p /work/egs/librispeech/s5 /work/egs/gop_speechocean762 /work/bin
ln -sfn "$K/src" /work/src
ln -sfn "$K/tools" /work/tools
ln -sfn "$K/egs/wsj" /work/egs/wsj
rm -rf "${S5:?}"
cp -a "$K/egs/gop_speechocean762/s5" "$S5"
ln -sfn /m13/data /work/egs/librispeech/s5/data
ln -sfn /m13/exp /work/egs/librispeech/s5/exp

# compute-gop changed in 2024; GOPT was trained on the 2021 features.
make -s -C /work/bin -f /recipe/Makefile

cp /recipe/local/* "$S5/local/"
sed -e 's#^data=.*#data=/data#' -e 's/^stage=1$/stage=2/' -e 's/^nj=25$/nj=16/' \
    -e 's#^model=.*#model=$librispeech_eg/exp/chain_cleaned/tdnn_1d_sp#' \
    -e 's#^lang=.*#lang=$librispeech_eg/data/lang_test_tgsmall#' \
    -e 's#\bcompute-gop --phone-map#/work/bin/compute-gop --phone-map#' \
    -e '/^local\/check_dependencies.sh/,$d' /recipe/run.sh > "$S5/run.sh"
cd "$S5"
bash run.sh
. ./path.sh
for part in train test; do
  copy-vector "scp:exp/gop_$part/feat.scp" "ark,t:/work/feat_$part.txt"
  cp data/lang_nosp/phones-pure.txt /work/phones-pure.txt
done
