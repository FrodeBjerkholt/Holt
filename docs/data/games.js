/* Games Holt has played, as cutechess-cli wrote them. Each comment is the mover's own report:
   {score/depth time}, the score in pawns from the side that moved, "M7" a mate in seven.
   For a graph from White's side, negate the scores of Black's moves. */
window.HoltData = window.HoltData || {};
window.HoltData.games = [
  {
    id: 'calvin-5',
    title: 'Holt against Calvin, mate by two pawns',
    white: 'Holt',
    black: 'Calvin 6.1.1',
    holt: 'white',
    event: 'Match, Holt 8c317b9 against Calvin 6.1.1, round 5',
    date: '11 December 2026',
    timeControl: '2 min + 1 s',
    result: '1-0',
    termination: 'White mates',
    fen: 'r1b1k2r/pp2npbp/1qnp2p1/2p1p3/4P3/2P3P1/PPNPNPBP/R1BQ1RK1 w kq - 4 9',
    story: 'From a level book position Holt gains room on the queenside, and at 22.Bd6 it counts itself four pawns up while Calvin still sees little wrong. The bishop and the knights take the black queenside apart, a rook reaches the seventh rank, and the black king is driven out and up the board to g5. There Holt gives a rook away to keep it: 38.Rg5+ is taken, and the h-pawn and the g-pawn mate.',
    highlight: 75, // the ply of Rg5+, counted from the standard initial position as PlyCount does
    pgn: `9. d3 {+0.67/15 7.5s} O-O {-0.23/6 7.0s} 10. b4 {+0.45/18 15s}
cxb4 {-0.23/17 5.2s} 11. cxb4 {+0.91/18 3.1s} a6 {-0.36/21 4.7s}
12. a4 {+0.90/19 6.6s} Qd8 {-0.41/20 5.3s} 13. Rb1 {+1.07/18 4.1s}
d5 {-0.34/23 7.5s} 14. b5 {+0.96/16 2.5s} axb5 {-0.52/22 6.1s}
15. axb5 {+1.37/17 3.5s} Na5 {-0.65/21 6.5s} 16. Ba3 {+1.21/17 3.3s}
dxe4 {-0.43/18 2.6s} 17. dxe4 {+0.41/18 3.3s} Bg4 {-0.43/20 8.1s}
18. Re1 {+1.57/20 3.5s} Qxd1 {-0.83/17 2.8s} 19. Rbxd1 {+1.72/19 2.4s}
Rfe8 {-0.79/18 4.0s} 20. Ne3 {+1.67/19 4.4s} Be6 {-0.85/18 6.6s}
21. Nc3 {+2.10/19 2.7s} Bf8 {-1.11/18 5.3s} 22. Bd6 {+4.32/16 1.9s}
f6 {-1.13/17 4.2s} 23. Ncd5 {+4.52/19 3.7s} Nxd5 {-1.36/16 4.4s}
24. exd5 {+5.45/18 1.7s} Bxd6 {-1.85/17 5.4s} 25. dxe6 {+3.83/20 4.9s}
Rad8 {-1.49/16 2.2s} 26. Ra1 {+3.44/20 3.8s} b6 {-1.56/17 4.4s}
27. Nd5 {+3.50/20 1.9s} Rxe6 {-1.88/15 2.5s} 28. Nxb6 {+4.18/20 3.7s}
Kg7 {-1.46/14 3.9s} 29. Nd5 {+4.90/17 2.0s} Nb3 {-1.51/13 2.6s}
30. Ra7+ {+6.09/18 3.8s} Kh6 {-1.46/14 3.1s} 31. Re4 {+8.78/16 1.7s}
Bc5 {-1.97/13 3.4s} 32. Rh4+ {+10.30/18 1.6s} Kg5 {-0.61/14 0.008s}
33. Raxh7 {+10.51/18 1.6s} Ra8 {-2.19/13 3.3s} 34. Bf3 {+17.76/16 1.5s}
Bxf2+ {-5.19/12 4.1s} 35. Kxf2 {+19.19/17 1.4s} Ra2+ {-5.75/15 2.7s}
36. Ke3 {+22.47/19 1.9s} Nd4 {-5.17/14 3.1s} 37. Rg4+ {+M7/8 0.059s}
Kf5 {-2.12/15 0.054s} 38. Rg5+ {+M5/1 0.011s} Kxg5 {-M4/2 0.079s}
39. h4+ {+M3/1 0.004s} Kf5 {+3.96/2 0.025s}
40. g4# {+M1/1 0.003s, White mates} 1-0`,
  },
  {
    id: 'calvin-123',
    title: 'Holt against Calvin, the h-pawn',
    white: 'Calvin 6.1.1',
    black: 'Holt',
    holt: 'black',
    event: 'Match, Holt 8c317b9 against Calvin 6.1.1, round 123',
    date: '11 December 2026',
    timeControl: '2 min + 1 s',
    result: '0-1',
    termination: 'Black wins by adjudication',
    fen: 'rn1qkb1r/pbpp1p2/1p2p2p/6p1/2PP4/3BP1P1/PP3PP1/RN1QK1NR w KQkq - 1 9',
    story: 'Holt castles long and sends the h-pawn down the board: h5, h4, h3. When it is taken the file is open, and both black rooks come down it. Calvin\'s king sets out across the board, to f3, e3 and d3, and Calvin calls itself hardly worse until the thirtieth move; the game is adjudicated with Holt more than thirty pawns ahead by its own count.',
    pgn: `9. Nf3 {+0.10/20 3.4s} Qe7 {+0.23/16 3.8s} 10. Nc3 {-0.22/20 5.2s}
Bg7 {-0.07/16 3.9s} 11. Rb1 {-0.10/19 5.3s} Nc6 {+0.51/15 1.9s}
12. Nb5 {-0.47/19 9.5s} O-O-O {+0.70/17 5.0s} 13. b4 {-0.23/19 6.2s}
Kb8 {+1.47/16 3.2s} 14. d5 {-0.65/20 8.2s} exd5 {+2.07/17 2.8s}
15. cxd5 {-0.68/18 2.5s} Ne5 {+1.85/18 2.7s} 16. d6 {-0.89/21 8.4s}
cxd6 {+1.85/17 2.3s} 17. Nxe5 {-0.78/20 5.4s} Bxe5 {+2.92/18 6.0s}
18. O-O {-1.39/20 7.4s} a6 {+3.88/18 3.5s} 19. Nd4 {-1.28/20 5.1s}
Bxd4 {+3.81/19 3.7s} 20. exd4 {-1.51/20 2.8s} h5 {+3.93/19 4.3s}
21. Re1 {-1.16/21 2.5s} Qf6 {+3.93/18 3.4s} 22. Be4 {-1.21/20 4.1s}
d5 {+4.07/17 2.6s} 23. Bc2 {-1.08/21 4.2s} h4 {+3.60/18 4.8s}
24. Qd2 {-1.19/21 6.0s} h3 {+3.85/17 6.3s} 25. Re5 {-1.04/21 4.3s}
Rdg8 {+5.21/17 3.0s} 26. gxh3 {-1.43/19 5.1s} Rxh3 {+5.19/19 2.8s}
27. Bf5 {-1.39/19 2.5s} Rh6 {+5.34/18 1.6s} 28. Rbe1 {-1.39/18 1.9s}
Ka7 {+5.97/19 1.9s} 29. Bg4 {-1.26/20 2.4s} Rgh8 {+6.00/20 2.2s}
30. Rf5 {-1.66/20 3.1s} Qg7 {+6.97/17 2.0s} 31. Kg2 {-2.21/19 2.7s}
f6 {+6.89/17 1.6s} 32. b5 {-2.27/18 2.9s} Rh2+ {+6.86/16 1.8s}
33. Kf3 {-2.41/17 2.1s} a5 {+8.34/17 1.7s} 34. Qb2 {-2.27/19 3.0s}
Qf7 {+8.01/18 3.5s} 35. Qe2 {-2.10/19 3.7s} Rc8 {+8.01/18 2.4s}
36. Qb2 {-2.61/18 2.7s} Rc4 {+10.25/18 2.7s} 37. a3 {-3.00/18 2.2s}
Qh7 {+12.52/16 1.6s} 38. Ke3 {-2.73/20 1.3s} Bc8 {+15.54/17 1.4s}
39. Qa1 {-5.31/16 3.5s} Rc2 {+26.29/17 2.2s} 40. Re2 {-7.46/16 2.6s}
Qe7+ {+30.42/20 2.0s} 41. Kd3 {-8.75/16 1.7s} Rxe2 {+31.29/21 1.4s}
42. Bxe2 {-8.49/17 1.5s} Qe4+ {+32.14/20 1.3s}
43. Kd2 {-8.99/19 2.1s, Black wins by adjudication} 0-1`,
  },
  {
    id: 'calvin-8',
    title: 'Holt against Calvin, a knight on d5',
    white: 'Holt',
    black: 'Calvin 6.1.1',
    holt: 'white',
    event: 'Match, Holt 8c317b9 against Calvin 6.1.1, round 8',
    date: '11 December 2026',
    timeControl: '2 min + 1 s',
    result: '1-0',
    termination: 'White wins by adjudication',
    fen: 'r1bq1rk1/ppp1npb1/2np2p1/4p2p/2P1P2P/2NP2P1/PP2NPB1/R1BQK2R w KQ - 1 9',
    story: 'A closed English in which both sides push the pawns before their own kings. Then 20.Nd5: when the knight is taken, the pawn that takes back opens the c-file. The bishop takes on a5, the queen goes in on c7 and takes the bishop on d7 with check. Holt counts four to six pawns where Calvin counts one, and the game is adjudicated.',
    pgn: `9. Bg5 {+0.86/14 2.3s} Qd7 {-0.42/17 12s} 10. O-O {+0.88/17 6.6s}
Kh7 {-0.44/18 6.9s} 11. a3 {+0.93/17 5.2s} a5 {-0.48/17 5.7s}
12. Qa4 {+0.93/19 8.9s} f6 {-0.41/17 5.3s} 13. Be3 {+0.95/16 2.2s}
g5 {-0.49/19 11s} 14. hxg5 {+1.40/16 2.6s} fxg5 {-0.34/15 2.8s}
15. Bxg5 {+0.99/16 2.8s} Qg4 {-0.50/18 6.7s} 16. Bd2 {+1.38/17 3.3s}
h4 {-0.64/17 8.2s} 17. f3 {+1.37/16 2.2s} Qg6 {-0.52/16 3.3s}
18. g4 {+0.93/17 2.9s} Bh6 {-0.40/15 3.1s} 19. Qc2 {+1.11/15 1.8s}
a4 {-0.43/16 4.1s} 20. Nd5 {+2.26/16 2.7s} Bd7 {-0.79/17 6.7s}
21. Rf2 {+2.18/17 3.8s} Nxd5 {-0.80/17 7.4s} 22. cxd5 {+4.26/17 2.3s}
Na5 {-0.60/17 3.0s} 23. Bxa5 {+4.55/16 1.9s} Rxa5 {-1.74/14 6.0s}
24. Qxc7 {+6.57/17 2.3s} Be3 {-2.20/13 5.2s} 25. Rf1 {+8.02/17 3.9s}
h3 {-2.13/13 5.0s} 26. Qxd7+ {+8.89/19 3.0s} Rf7 {-2.64/14 2.6s}
27. Qd8 {+11.13/17 2.0s} Rc5 {-2.91/14 3.5s} 28. Bxh3 {+12.55/17 2.7s}
Rc2 {-3.84/15 4.7s} 29. Kh2 {+12.58/16 2.7s} Qh6 {-3.45/13 2.7s}
30. Rg2 {+15.39/18 2.8s} Rxe2 {-3.87/14 3.0s} 31. Rxe2 {+17.27/16 1.8s}
Bg5 {-4.16/15 2.2s} 32. Qe8 {+19.44/17 2.5s} Bf4+ {-4.51/15 2.1s}
33. Kg2 {+20.53/17 1.7s} Kg7 {-4.86/15 1.6s} 34. g5 {+21.38/18 2.1s}
Qxg5+ {-5.70/13 3.0s} 35. Kh1 {+25.37/17 2.1s} Bg3 {-7.08/12 2.9s}
36. Rg2 {+31.72/18 2.0s} Rf4 {-7.77/12 3.3s} 37. Rc1 {+45.36/21 1.6s}
Rf7 {-9.12/13 0.98s} 38. Rc8 {+55.18/23 1.9s}
Kf6 {-13.89/12 1.6s, White wins by adjudication} 1-0`,
  },
  {
    id: 'bread-115',
    title: 'Holt against Bread, a bishop on h3',
    white: 'Bread 4.0.0',
    black: 'Holt',
    holt: 'black',
    event: 'Match, Holt 8c317b9 against Bread 4.0.0, round 115',
    date: '11 December 2026',
    timeControl: '2 min + 1 s',
    result: '0-1',
    termination: 'Black wins by adjudication',
    fen: 'r1bqr1k1/ppp1bppp/2n2n2/3p4/8/1P2PN2/PB1PBPPP/RN1Q1RK1 w - - 5 9',
    story: 'Holt, with the black pieces, throws its pieces at the white king. 18...Bxh3 offers the bishop, 19...Ng3 a knight, and when that one is taken the other knight lands on e3. For some moves the two engines agree that it all comes to nothing, 0.00 on both sides. Then 25.Bb2 goes wrong: Bread still counts itself a pawn down where Holt counts ten up, and 25...Ng4 with 26...Rxe1 wins a whole rook.',
    pgn: `9. a3 {+0.13/19 7.0s} Bf5 {-0.11/18 6.5s} 10. b4 {+0.01/19 6.6s}
h6 {0.00/18 5.0s} 11. h3 {+0.09/20 6.4s} Bf8 {+0.02/16 1.9s}
12. Qb3 {+0.30/20 6.1s} a5 {0.00/17 2.8s} 13. b5 {+0.76/20 4.9s}
a4 {-0.48/18 4.0s} 14. Qd1 {+0.60/19 4.2s} Na5 {-0.14/18 3.3s}
15. Qxa4 {+0.84/19 3.9s} Nc4 {-0.10/19 4.8s} 16. Qb3 {+0.67/20 4.3s}
Ne4 {-0.35/19 5.1s} 17. Bc3 {+0.81/19 3.8s} Qd7 {+1.34/15 2.8s}
18. d3 {-0.89/17 3.8s} Bxh3 {+0.72/17 2.8s} 19. Ne1 {-1.14/18 4.9s}
Ng3 {+0.78/18 3.6s} 20. fxg3 {-0.45/19 3.6s} Nxe3 {+0.63/20 4.4s}
21. Rf2 {-0.24/20 4.2s} Bd6 {+0.21/21 11s} 22. Bh5 {-0.60/19 3.2s}
g6 {+0.75/18 3.0s} 23. Bf3 {0.00/19 4.3s} d4 {0.00/18 5.8s}
24. Bxd4 {0.00/20 4.1s} Bxg3 {0.00/19 2.0s} 25. Bb2 {-1.11/21 4.0s}
Ng4 {+10.78/17 1.9s} 26. Rf1 {-7.63/18 3.9s} Rxe1 {+12.12/18 2.8s}
27. Rxe1 {-8.31/19 3.7s} Bxe1 {+13.66/17 1.9s} 28. Qd1 {-8.92/18 3.6s}
Bf2+ {+16.58/21 2.7s} 29. Kh1 {-10.25/19 2.3s, Black wins by adjudication} 0-1`,
  },
];
