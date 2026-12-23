#!/usr/bin/env bash
# Prints the pictures the window test took and that shots.txt names into the CI log, as text between
# markers, for whoever reviews a change to the interface without a screen of their own. An empty
# shots.txt prints nothing.
set -euo pipefail
folder="$1"
tag="$2"
here="$(cd "$(dirname "$0")" && pwd)"
while read -r name; do
    name="${name%$'\r'}" # a checkout on Windows
    [ -n "$name" ] && [ -f "$folder/$name.jpg" ] || continue
    echo "SHOT-BEGIN $tag $name $(stat -c %s "$folder/$name.jpg" 2>/dev/null || stat -f %z "$folder/$name.jpg")"
    base64 < "$folder/$name.jpg" | tr -d '\n' | fold -w 4000
    echo
    echo "SHOT-END"
done < "$here/shots.txt"
