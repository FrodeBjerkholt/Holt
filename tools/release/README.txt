Holt, a UCI chess engine by Frode Bjerkholt
https://github.com/FrodeBjerkholt/Holt

This package carries its own Java runtime, so nothing needs installing. Point the GUI at the engine:

  Windows  Holt\Holt.exe
  Linux    Holt/bin/Holt

and keep the folder whole: the launcher finds the runtime and the engine beside it.

Options: Hash (256 MB unless set, up to 2048 MB in this package), Threads, Ponder, MultiPV, SyzygyPath,
UCI_Chess960, MoveOverhead (30 ms unless set) and others; the GUI lists them all. The network is built in. Started in
a terminal, the engine answers `bench` by searching sixteen positions to depth 14; the node count it prints is the one
in the release notes.

The virtual machine is started with --add-modules jdk.incubator.vector -XX:+UseSerialGC -Xmx3g -Xmn128m
-XX:+DisplayVMOutputToStderr, as the file Holt\app\Holt.cfg (Holt/lib/app/Holt.cfg on Linux) says, one java-options
line each. A larger Hash needs a larger heap: run the jar from the release with a Java 27 of your own, a larger -Xmx
and -Xmn128m, which lets the table have nearly all of it. Large pages make Holt about five percent faster where the
system gives them; the engine says at its first isready which line to add at the end of that file. On Windows they
take the whole heap of three gigabytes when the engine starts.

The network is Holt's own, taught only from Holt's self-play: every position was scored by its own search, and every
move after any opening book was played by Holt. Most of it, the second generation to the fiftieth, was played to a
hard 2,000 nodes a move; the games since are searched to a soft 5,000. The README at the address above tells the
whole of it.

Holt is free software under the GNU General Public License, version 3 or later; see LICENSE. The source is at the
address above.
