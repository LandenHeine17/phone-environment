#!/bin/bash
# What takes the room in an APK: sizes.sh app.apk
echo "$(stat -c %s "$1") $(basename "$1")"
unzip -v "$1" | awk '$1 ~ /^[0-9]+$/ && $1 > 200000 && NF >= 8 {print $3, $1, $8}' | sort -rn | head -${2:-40}
