#!/bin/sh
set -eu

android_root=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
temp_dir=$(mktemp -d)
trap 'rm -rf "$temp_dir"' EXIT HUP INT TERM

javac --release 17 -Xlint:all -Werror -d "$temp_dir" \
  "$android_root/app/src/main/java/com/shacktar/eraempires/CampaignSaveTransaction.java" \
  "$android_root/app/src/test/java/com/shacktar/eraempires/CampaignSaveTransactionTest.java"
java -cp "$temp_dir" com.shacktar.eraempires.CampaignSaveTransactionTest
