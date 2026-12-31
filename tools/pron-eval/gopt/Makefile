# Builds the 2021 compute-gop against the libraries of the Kaldi image.
KALDI = /opt/kaldi/src
include $(KALDI)/kaldi.mk

compute-gop: /recipe/compute-gop.cc
	$(CXX) $(CXXFLAGS) -I$(KALDI) -o $@ $< -L$(KALDI)/lib -Wl,-rpath,$(KALDI)/lib \
		-lkaldi-hmm -lkaldi-tree -lkaldi-util -lkaldi-matrix -lkaldi-base $(LDFLAGS) $(LDLIBS)
