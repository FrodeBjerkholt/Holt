/* Games Holt has played, as cutechess-cli wrote them. Each comment is the mover's own report:
   {score/depth time}, the score in pawns from the side that moved, "M7" a mate in seven.
   For a graph from White's side, negate the scores of Black's moves. */
window.HoltData = window.HoltData || {};
window.HoltData.games = [
  {
    id: 'calvin-837',
    title: 'Holt against Calvin, a rook given away',
    white: 'Calvin 6.1.1',
    black: 'Holt',
    holt: 'black',
    event: 'Gauntlet, Holt fed1f2f against Calvin 6.1.1, round 837',
    date: '27 November 2026',
    timeControl: '8 s + 0.08 s',
    result: '0-1',
    termination: 'Black mates',
    fen: 'rn1qk2r/pbppnpb1/1p2p1pp/4P3/3P4/2NQ1N2/PPP2PPP/R1B1KB1R b KQkq - 3 8',
    story: 'From an unbalanced book position, Holt castles long and sends the pawns at Calvin\'s king: g5, g4, h5, g3, h4. When the file opens, the rook goes to h1 and is taken. The queen follows to f2, the other rook to h8, and the bishop that steps in the way is taken with mate.',
    highlight: 64, // the ply of Rh1+, counted from the standard initial position as PlyCount does
    pgn: `8... Nbc6 {+1.79/13 0.242s} 9. Ne4 {-0.95/18 0.756s} d6 {+2.63/14 0.241s}
10. Nf6+ {-0.91/18 0.811s} Bxf6 {+2.57/14 0.168s} 11. exf6 {-0.94/17 0.237s}
Ng8 {+2.61/16 0.414s} 12. c4 {-0.95/17 0.568s} Qxf6 {+2.03/17 0.646s}
13. Bd2 {-1.11/17 0.320s} O-O-O {+1.74/15 0.440s} 14. Bc3 {-0.80/17 0.381s}
Nge7 {+1.60/15 0.390s} 15. b4 {-0.70/16 0.226s} Qf5 {+1.65/15 0.780s}
16. Qd1 {-0.55/16 0.586s} g5 {+2.85/14 0.158s} 17. Bd3 {-0.41/17 0.191s}
Qf6 {+2.50/15 0.368s} 18. Rc1 {-0.45/16 0.205s} g4 {+4.03/14 0.114s}
19. d5 {-1.67/15 0.224s} Ne5 {+2.69/15 0.197s} 20. Nxe5 {-1.67/15 0.226s}
dxe5 {+3.60/16 0.230s} 21. O-O {-1.62/16 0.285s} exd5 {+4.05/16 0.351s}
22. Re1 {-1.68/17 0.248s} d4 {+3.43/14 0.130s} 23. Bd2 {-1.49/18 0.170s}
Kb8 {+3.71/14 0.178s} 24. a4 {-1.48/17 0.181s} h5 {+4.13/16 0.217s}
25. c5 {-1.48/17 0.173s} Nd5 {+4.89/16 0.583s} 26. cxb6 {-2.05/16 0.414s}
cxb6 {+5.61/15 0.181s} 27. a5 {-1.76/16 0.194s} Nc3 {+5.20/15 0.191s}
28. Bxc3 {-1.21/15 0.202s} dxc3 {+6.64/14 0.081s} 29. Rxc3 {-1.06/16 0.135s}
g3 {+8.76/15 0.123s} 30. hxg3 {-3.68/14 0.199s} h4 {+10.69/15 0.162s}
31. Qb3 {-3.45/14 0.316s} hxg3 {+23.45/16 0.101s} 32. fxg3 {-3.40/15 0.204s}
Rh1+ {+M11/19 0.027s} 33. Kxh1 {-1.07/15 0.000s} Qf2 {+M9/1 0.000s}
34. Rc8+ {-M8/7 0.004s} Rxc8 {+M7/1 0.000s} 35. Qd5 {-M6/1 0.000s}
Rh8+ {+M3/1 0.000s} 36. Bh7 {-2.48/1 0.000s} Rxh7# {+M1/1 0.000s, Black mates}
0-1`,
  },
  {
    id: 'calvin-440',
    title: 'Holt against Calvin, a pawn to h6',
    white: 'Holt',
    black: 'Calvin 6.1.1',
    holt: 'white',
    event: 'Gauntlet, Holt fed1f2f against Calvin 6.1.1, round 440',
    date: '27 November 2026',
    timeControl: '8 s + 0.08 s',
    result: '1-0',
    termination: 'White mates',
    fen: 'r2qk1nr/1ppnppbp/p2p2p1/8/3PPPb1/3BBN2/PPP3PP/RN1QK2R w KQkq - 2 7',
    story: 'Holt gives up the centre pawn on d4 to bring the queen to f6 and the rooks to the middle. Then the h-pawn walks: h4, h5, h6, and at the third step the evaluation leaps past forty pawns. Calvin throws a knight and a queen in the way; the mate on g7 comes anyway.',
    pgn: `7. c3 {+1.23/14 0.310s} e5 {-0.78/18 0.344s} 8. O-O {+1.85/15 0.229s}
Bh6 {-0.80/18 0.363s} 9. Qd2 {+1.63/16 0.146s} Bxf3 {-0.77/18 0.477s}
10. Rxf3 {+1.45/17 0.305s} Ngf6 {-0.87/19 0.408s} 11. fxe5 {+1.75/17 0.331s}
Bxe3+ {-0.80/17 0.288s} 12. Qxe3 {+1.43/17 0.254s} dxe5 {-0.88/18 0.289s}
13. Nd2 {+1.25/17 0.355s} Ng4 {-0.95/19 0.577s} 14. Qe2 {+1.36/13 0.177s}
exd4 {-0.68/16 0.216s} 15. cxd4 {+1.05/13 0.181s} Nf8 {-1.02/18 0.234s}
16. Nb3 {+1.34/15 0.181s} Ne6 {-0.67/18 0.263s} 17. Rff1 {+1.62/15 0.288s}
Nxd4 {-0.73/19 0.306s} 18. Qxg4 {+1.22/17 0.284s} Nxb3 {-0.68/18 0.219s}
19. Rad1 {+3.32/19 0.663s} Nd4 {-1.09/19 0.336s} 20. Bc4 {+5.21/18 0.500s}
O-O {-1.05/17 0.140s} 21. b4 {+4.95/18 0.224s} b6 {-1.24/16 0.248s}
22. Qf4 {+3.96/17 0.364s} Qd7 {-1.29/18 0.286s} 23. Qf6 {+5.01/15 0.134s}
Rad8 {-0.88/18 0.158s} 24. h4 {+9.21/14 0.105s} a5 {-2.46/17 0.240s}
25. h5 {+13.03/17 0.137s} b5 {-4.66/16 0.465s} 26. h6 {+41.59/17 0.118s}
Nf3+ {-10.64/14 0.226s} 27. gxf3 {+M5/15 0.005s} Qd4+ {-M4/3 0.000s}
28. Rxd4 {+M3/1 0.000s} c6 {-M2/2 0.000s} 29. Qg7# {+M1/1 0.000s, White mates}
1-0`,
  },
  {
    id: 'holt-1324',
    title: 'Holt against itself, a bishop on h7',
    white: 'Holt',
    black: 'Holt',
    holt: 'both',
    event: 'SPRT b911869 against a wider correction history, round 1324',
    date: '13 November 2026',
    timeControl: '8 s + 0.08 s',
    result: '1-0',
    termination: 'White mates',
    fen: 'r1bqkb1r/1pp1pppp/pn3n2/3P4/2BPN3/5P2/PPP3PP/R1BQK1NR w KQkq - 2 9',
    story: 'Two builds of Holt, one with a change under trial and one without, as every change is tested. White castles long, opens the g-file, and once the black queen is drawn off the bishop lands on h7. The king is walked out into the open and the rook arrives on h8.',
    pgn: `9. Bb3 {+1.55/14 0.257s} Nbxd5 {-1.41/13 0.231s} 10. c4 {+1.54/15 0.317s}
Nb6 {-1.10/15 0.673s} 11. Bf4 {+1.13/14 0.780s} Nbd7 {-0.54/15 0.537s}
12. Nxf6+ {+0.92/14 0.452s} Nxf6 {-0.66/15 0.243s} 13. Qd2 {+1.13/15 0.321s}
e6 {-1.03/15 0.282s} 14. Bc2 {+0.91/15 0.522s} c5 {-0.33/13 0.191s}
15. Ne2 {+1.39/13 0.130s} b5 {-0.76/14 0.264s} 16. O-O-O {+1.15/13 0.121s}
cxd4 {-0.70/14 0.290s} 17. Nxd4 {+0.52/14 0.403s} Bd7 {-1.50/13 0.157s}
18. g4 {+0.81/15 0.717s} bxc4 {-0.74/13 0.206s} 19. Nf5 {+0.97/13 0.156s}
Qb6 {-2.67/14 0.626s} 20. Qc3 {+2.85/12 0.129s} Qb5 {-3.73/14 0.694s}
21. a4 {+3.10/13 0.140s} Qc6 {-4.49/16 0.630s} 22. Nd6+ {+4.63/14 0.152s}
Bxd6 {-5.17/15 0.139s} 23. Rxd6 {+4.97/15 0.115s} Qb7 {-3.63/16 0.378s}
24. Bg5 {+3.76/12 0.154s} O-O {-2.94/13 0.139s} 25. Bxf6 {+4.60/14 0.222s}
gxf6 {-2.35/13 0.117s} 26. Rg1 {+3.50/14 0.600s} Bc6 {-3.01/14 0.426s}
27. Qxf6 {+5.22/13 0.145s} Rfb8 {-4.52/13 0.490s} 28. Rxc6 {+6.18/15 0.331s}
Qxc6 {-11.20/14 0.177s} 29. Qh6 {+9.22/15 0.098s} Qe8 {-18.51/15 0.202s}
30. Bxh7+ {+M11/17 0.074s} Kh8 {-18.51/1 0.000s} 31. Qf6+ {+M9/1 0.000s}
Kxh7 {+2.44/1 0.000s} 32. Rg3 {+M7/1 0.000s} Qf8 {-M6/7 0.002s}
33. Rh3+ {+M5/6 0.000s} Qh6+ {-M4/2 0.000s} 34. Rxh6+ {+M3/1 0.000s}
Kg8 {-M2/1 0.000s} 35. Rh8# {+M1/1 0.000s, White mates} 1-0`,
  },
];
