#!/usr/bin/env bash
#
# This file is part of Holt, a UCI chess engine written in Kotlin.
#
# Copyright (c) 2026. Frode Bjerkholt <frode.bjerkholt@gmail.com>.
#
# This program is free software: you can redistribute it and/or modify
# it under the terms of the GNU General Public License as published by
# the Free Software Foundation, either version 3 of the License, or
# (at your option) any later version.
#
# This program is distributed in the hope that it will be useful,
# but WITHOUT ANY WARRANTY; without even the implied warranty of
# MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
# GNU General Public License for more details.
#
# You should have received a copy of the GNU General Public License
# along with this program. If not, see <https://www.gnu.org/licenses/>.
#
# Plays a short UCI session with a packaged engine the way a GUI would, through stdin and stdout, and fails unless it
# names the version it was built as, takes the hash sizes a rating list asks for, and finishes the bench. The bench's
# node count is printed last, for the caller to hold against the plain jar's: the same count says the package runs the
# same engine, and a launcher that lost a flag or a module fails here rather than in a tester's first game.
#
# Usage: smoke.sh <version> <command> [arguments...]

set -euo pipefail

version=$1
shift

session='uci
setoption name Hash value 256
setoption name Hash value 1024
setoption name Hash value 2048
setoption name Hash value 2048
isready
bench
quit'

# An engine that fails still leaves its lines, and the checks below say what was missing from them.
out=$(printf '%s\n' "$session" | { "$@" || true; } | tr -d '\r')
printf '%s\n' "$out" >&2

expect() {
    if ! grep -qxF "$1" <<<"$out"; then
        echo "smoke: no line '$1'" >&2
        exit 1
    fi
}

expect "id name Holt $version"
expect "uciok"
expect "readyok"

if grep -q "no memory" <<<"$out"; then
    echo "smoke: a hash size was refused" >&2
    exit 1
fi

nodes=$(sed -n 's/^bench depth [0-9]*: \([0-9]*\) nodes .*/\1/p' <<<"$out")
if [ -z "$nodes" ]; then
    echo "smoke: no bench result" >&2
    exit 1
fi

echo "$nodes"
