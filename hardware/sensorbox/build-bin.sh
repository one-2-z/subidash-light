#!/bin/sh
# Builds the SensorBox firmware for the ESP32 boards: the ESP32-S3 (assets: sensorbox/bin/sensorbox-esp32s3.bin) and the
# ESP32-C3 SuperMini (sensorbox/bin/sensorbox-esp32c3.bin). Each is one image for address 0: bootloader,
# partitions and the program. Writes bin/manifest.json with the sketch's hash, so a unit test fails when sensorbox.ino
# changes and the files were not rebuilt. The AVR boards: build-hex.sh.
# Usage: ./build-bin.sh [esp32s3|esp32c3]  (a board named: only that image is rebuilt, the other stays as it is; the
# manifest is written for both either way).
# Needs arduino-cli with the esp32 core pinned below (the same as the colour screen's).
set -e
cd "$(dirname "$0")"
CORE=esp32:esp32@3.3.10
URL=https://espressif.github.io/arduino-esp32/package_esp32_index.json
arduino-cli core install "$CORE" --additional-urls "$URL" >/dev/null
mkdir -p bin
ONLY="$1"

# build <name> <fqbn>: the merged image is padded with 0xFF to the whole flash; only up to the program's end goes into the app
build() {
  OUT=$(mktemp -d)
  arduino-cli compile --fqbn "$2" --output-dir "$OUT" . >/dev/null
  python3 -c "import sys; d=open(sys.argv[1],'rb').read().rstrip(b'\\xff'); n=(len(d)+4095)//4096*4096; open(sys.argv[2],'wb').write(d+b'\\xff'*(n-len(d)))" \
    "$OUT/sensorbox.ino.merged.bin" "bin/sensorbox-$1.bin"
  rm -r "$OUT"
}

# the USB of the chip itself as Serial, like the colour screen: the app flashes it the same way
if [ -z "$ONLY" ] || [ "$ONLY" = esp32s3 ]; then
  build esp32s3 "esp32:esp32:esp32s3:USBMode=hwcdc,CDCOnBoot=cdc,FlashSize=4M,PartitionScheme=default,PSRAM=disabled"
fi
# the C3's USB is always the chip's own serial/JTAG; CDC On Boot makes it Serial
if [ -z "$ONLY" ] || [ "$ONLY" = esp32c3 ]; then
  build esp32c3 "esp32:esp32:esp32c3:CDCOnBoot=cdc,FlashSize=4M,PartitionScheme=default"
fi

python3 - "$CORE" <<'PY'
import hashlib, json, sys
def sha(p): return hashlib.sha256(open(p, 'rb').read()).hexdigest()
# the sketch's hash is EOL-independent (CRLF is folded to LF): a Windows working copy
# must hash the same as the LF checkout the test reads, or the test rots per machine
def sha_ino(p): return hashlib.sha256(open(p, 'rb').read().replace(b'\r\n', b'\n')).hexdigest()
files = {}
for b in ("esp32s3", "esp32c3"):
    p = f"bin/sensorbox-{b}.bin"
    files[b] = {"sha256": sha(p), "bytes": len(open(p, "rb").read())}
json.dump({"ino_sha256": sha_ino("sensorbox.ino"), "core": sys.argv[1], "files": files}, open("bin/manifest.json", "w"), indent=1)
print(json.dumps(files))
PY
