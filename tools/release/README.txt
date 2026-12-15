Holt, a UCI chess engine by Frode Bjerkholt
https://github.com/FrodeBjerkholt/Holt

This package carries its own Java runtime, so nothing needs installing. Point the GUI at the engine:

  Windows  Holt\Holt.exe
  Linux    Holt/bin/Holt

and keep the folder whole: the launcher finds the runtime and the engine beside it.

Options: Hash (up to 1024 MB in this package), Threads, Ponder, MultiPV, SyzygyPath, UCI_Chess960, MoveOverhead
(30 ms unless set) and others; the GUI lists them all. The network is built in. Started in a terminal, the engine
answers `bench` by searching sixteen positions to depth 14; the node count it prints is the one in the release notes.

The virtual machine is started with --add-modules jdk.incubator.vector -XX:+UseSerialGC -Xmx2g. A larger Hash
needs a larger heap: run the jar from the release with a Java 27 of your own and a larger -Xmx.

Holt is free software under the GNU General Public License, version 3 or later; see LICENSE. The source is at the
address above.
