#!/usr/bin/env bash
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
parent_namespace="$(readlink /proc/self/ns/net)"
exec unshare --user --map-root-user --net env -i PATH="$PATH" LANG=C.UTF-8 \
  NEXTDO_PARENT_NET="$parent_namespace" python "$here/lab.py"
