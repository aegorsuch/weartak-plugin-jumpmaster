#!/usr/bin/env bash
set -euo pipefail

if [[ ! "${CI_JOB_TOKEN:-}" =~ ^[A-Za-z0-9._-]+$ ]]; then
    echo "ERROR: A valid CI_JOB_TOKEN is required to fetch the WearTAK SDK." >&2
    exit 1
fi

ref="597436c28a82c1c00a62ae9936040eb26c7ba851"
api="https://git.tak.gov/api/v4/projects/6730/repository/files"
tmp="$(mktemp -d)"
trap 'rm -f "$tmp/debug.aar" "$tmp/release.aar"; rmdir "$tmp"' EXIT

for variant in debug release; do
    case "$variant" in
        debug) expected="4a02c90b3bee6a0c63337640e8fe609626b8758be4c4d359e4ec8ac2710458d2" ;;
        release) expected="d0dc15f6f7ad7c70003c832c672483d798df76e1968b12911ae76914b4a38b4f" ;;
    esac
    url="$api/app%2Flibs%2Fweartak-plugin-sdk-$variant.aar/raw?ref=$ref"
    printf 'header = "JOB-TOKEN: %s"\n' "$CI_JOB_TOKEN" |
        curl --config - --fail --silent --show-error "$url" --output "$tmp/$variant.aar"
    printf '%s  %s\n' "$expected" "$tmp/$variant.aar" | sha256sum --check --status || {
        echo "ERROR: WearTAK $variant SDK checksum mismatch." >&2
        exit 1
    }
done

mkdir -p app/libs
cp "$tmp/debug.aar" app/libs/weartak-plugin-sdk-debug.aar
cp "$tmp/release.aar" app/libs/weartak-plugin-sdk-release.aar
