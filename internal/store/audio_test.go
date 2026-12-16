package store

import (
	"bytes"
	"encoding/binary"
	"os"
	"os/exec"
	"path/filepath"
	"runtime"
	"slices"
	"strconv"
	"testing"

	"github.com/mewkiz/flac"
)

func TestFLACBlockSizes(t *testing.T) {
	for _, n := range []int{1, 16, 4095, 4096, 4097, 25920, 80000} {
		t.Run(strconv.Itoa(n), func(t *testing.T) {
			want := make([]float32, max(n, minFLACSamples))
			for i := range n {
				want[i] = float32(i%251-125) / 256
			}
			b, err := EncodeFLAC(want[:n])
			if err != nil {
				t.Fatal(err)
			}
			stream, err := flac.New(bytes.NewReader(b))
			if err != nil {
				t.Error(err)
			} else {
				defer stream.Close()
				info := stream.Info
				if info.BlockSizeMin != info.BlockSizeMax || info.NSamples != uint64(len(want)) {
					t.Errorf("STREAMINFO: %+v", info)
				}
			}
			got, err := DecodeFLAC(b)
			if err != nil || !slices.Equal(got, want) {
				t.Errorf("DecodeFLAC: got %d samples, want %d with identical PCM: %v", len(got), len(want), err)
			}
			if runtime.GOOS == "darwin" {
				t.Run("afconvert", func(t *testing.T) { checkAudioToolbox(t, b, want) })
			}
		})
	}
}

func checkAudioToolbox(t *testing.T, b []byte, want []float32) {
	tool, err := exec.LookPath("afconvert")
	if err != nil {
		t.Skip("afconvert unavailable")
	}
	dir := t.TempDir()
	src, dst := filepath.Join(dir, "in.flac"), filepath.Join(dir, "out.wav")
	if err := os.WriteFile(src, b, 0600); err != nil {
		t.Fatal(err)
	}
	if out, err := exec.Command(tool, "-f", "WAVE", "-d", "LEI16", src, dst).CombinedOutput(); err != nil {
		t.Fatalf("afconvert: %v: %s", err, out)
	}
	wav, err := os.ReadFile(dst)
	if err != nil {
		t.Fatal(err)
	}
	// AudioToolbox may insert a filler chunk before the PCM.
	for off := 12; off+8 <= len(wav); {
		size := int(binary.LittleEndian.Uint32(wav[off+4:]))
		start := off + 8
		if string(wav[off:off+4]) == "data" {
			if size != 2*len(want) || start+size > len(wav) {
				t.Fatalf("WAV data size %d, want %d", size, 2*len(want))
			}
			for i, s := range want {
				if v := int16(binary.LittleEndian.Uint16(wav[start+i*2:])); v != int16(s*32768) {
					t.Fatalf("sample %d: got %d, want %d", i, v, int16(s*32768))
				}
			}
			return
		}
		off = start + size + size%2
	}
	t.Fatal("missing WAV data")
}

func TestDecodeFLACShortFinalBlockHeader(t *testing.T) {
	want := make([]float32, 4097)
	want[4096] = 0.5
	b, err := EncodeFLAC(want)
	if err != nil {
		t.Fatal(err)
	}
	// Older recordings report the final block's length as STREAMINFO's minimum.
	binary.BigEndian.PutUint16(b[8:], 1)
	got, err := DecodeFLAC(b)
	if err != nil || !slices.Equal(got, want) {
		t.Fatalf("decoded %d samples: %v", len(got), err)
	}
	if binary.BigEndian.Uint16(b[8:]) != 1 {
		t.Fatal("modified input")
	}
}
