;; Holt's network sums with WebAssembly's 128-bit vectors, which Kotlin/Wasm cannot write.
;;
;; The Kotlin module imports these functions directly ("holtsimd" in its import object), so a call is a plain
;; wasm-to-wasm call with no JavaScript between. Everything the loops touch lives in this module's own memory: the
;; network file as the bullet trainer wrote it, copied in by the page, and every running sum the accumulators keep,
;; handed out by alloc. Kotlin holds only addresses.
;;
;; Rows and sums are sixteen-bit numbers that wrap, exactly as the plain Kotlin loops wrap, so the sums come out the
;; same to the last bit and the search does not change: a search to a fixed depth visits the nodes the jar visits.
(module
  (memory (export "memory") 1)

  ;; The next free byte; nothing is ever given back.
  (global $heap (mut i32) (i32.const 64))

  ;; The width in bytes (hidden times two), and where the parts of the network are.
  (global $bytes (mut i32) (i32.const 0))
  (global $weights (mut i32) (i32.const 0))
  (global $biases (mut i32) (i32.const 0))
  (global $outWeights (mut i32) (i32.const 0))
  (global $outBiases (mut i32) (i32.const 0))

  ;; n bytes, aligned to 16, growing the memory as needed.
  (func (export "alloc") (param $n i32) (result i32)
    (local $at i32) (local $end i32) (local $have i32)
    (local.set $at (i32.and (i32.add (global.get $heap) (i32.const 15)) (i32.const -16)))
    (local.set $end (i32.add (local.get $at) (local.get $n)))
    (local.set $have (i32.shl (memory.size) (i32.const 16)))
    (if (i32.gt_u (local.get $end) (local.get $have))
      (then
        (if (i32.eq
              (memory.grow (i32.shr_u (i32.add (i32.sub (local.get $end) (local.get $have)) (i32.const 65535))
                                      (i32.const 16)))
              (i32.const -1))
          (then unreachable))))
    (global.set $heap (local.get $end))
    (local.get $at))

  (func (export "setup") (param $hidden i32) (param $weights i32) (param $biases i32) (param $outWeights i32)
                         (param $outBiases i32)
    (global.set $bytes (i32.shl (local.get $hidden) (i32.const 1)))
    (global.set $weights (local.get $weights))
    (global.set $biases (local.get $biases))
    (global.set $outWeights (local.get $outWeights))
    (global.set $outBiases (local.get $outBiases)))

  ;; Where the row that begins at element `row` of the feature weights is.
  (func $row (param $row i32) (result i32)
    (i32.add (global.get $weights) (i32.shl (local.get $row) (i32.const 1))))

  (func (export "copy") (param $dst i32) (param $src i32)
    (memory.copy (local.get $dst) (local.get $src) (global.get $bytes)))

  (func (export "copyBiases") (param $dst i32)
    (memory.copy (local.get $dst) (global.get $biases) (global.get $bytes)))

  (func (export "addRow") (param $sums i32) (param $row i32)
    (local $w i32) (local $i i32)
    (local.set $w (call $row (local.get $row)))
    (loop $l
      (v128.store (i32.add (local.get $sums) (local.get $i))
        (i16x8.add (v128.load (i32.add (local.get $sums) (local.get $i)))
                   (v128.load (i32.add (local.get $w) (local.get $i)))))
      (br_if $l (i32.lt_u (local.tee $i (i32.add (local.get $i) (i32.const 16))) (global.get $bytes)))))

  (func (export "subtractRow") (param $sums i32) (param $row i32)
    (local $w i32) (local $i i32)
    (local.set $w (call $row (local.get $row)))
    (loop $l
      (v128.store (i32.add (local.get $sums) (local.get $i))
        (i16x8.sub (v128.load (i32.add (local.get $sums) (local.get $i)))
                   (v128.load (i32.add (local.get $w) (local.get $i)))))
      (br_if $l (i32.lt_u (local.tee $i (i32.add (local.get $i) (i32.const 16))) (global.get $bytes)))))

  ;; A quiet move: dst = src + added - removed, read once and written once.
  (func (export "addOneRemoveOne") (param $dst i32) (param $src i32) (param $a i32) (param $r i32)
    (local $i i32)
    (local.set $a (call $row (local.get $a)))
    (local.set $r (call $row (local.get $r)))
    (loop $l
      (v128.store (i32.add (local.get $dst) (local.get $i))
        (i16x8.sub
          (i16x8.add (v128.load (i32.add (local.get $src) (local.get $i)))
                     (v128.load (i32.add (local.get $a) (local.get $i))))
          (v128.load (i32.add (local.get $r) (local.get $i)))))
      (br_if $l (i32.lt_u (local.tee $i (i32.add (local.get $i) (i32.const 16))) (global.get $bytes)))))

  ;; A capture.
  (func (export "addOneRemoveTwo") (param $dst i32) (param $src i32) (param $a i32) (param $r i32) (param $r2 i32)
    (local $i i32)
    (local.set $a (call $row (local.get $a)))
    (local.set $r (call $row (local.get $r)))
    (local.set $r2 (call $row (local.get $r2)))
    (loop $l
      (v128.store (i32.add (local.get $dst) (local.get $i))
        (i16x8.sub
          (i16x8.sub
            (i16x8.add (v128.load (i32.add (local.get $src) (local.get $i)))
                       (v128.load (i32.add (local.get $a) (local.get $i))))
            (v128.load (i32.add (local.get $r) (local.get $i))))
          (v128.load (i32.add (local.get $r2) (local.get $i)))))
      (br_if $l (i32.lt_u (local.tee $i (i32.add (local.get $i) (i32.const 16))) (global.get $bytes)))))

  ;; Castling.
  (func (export "addTwoRemoveTwo") (param $dst i32) (param $src i32) (param $a i32) (param $a2 i32) (param $r i32)
                                   (param $r2 i32)
    (local $i i32)
    (local.set $a (call $row (local.get $a)))
    (local.set $a2 (call $row (local.get $a2)))
    (local.set $r (call $row (local.get $r)))
    (local.set $r2 (call $row (local.get $r2)))
    (loop $l
      (v128.store (i32.add (local.get $dst) (local.get $i))
        (i16x8.sub
          (i16x8.sub
            (i16x8.add
              (i16x8.add (v128.load (i32.add (local.get $src) (local.get $i)))
                         (v128.load (i32.add (local.get $a) (local.get $i))))
              (v128.load (i32.add (local.get $a2) (local.get $i))))
            (v128.load (i32.add (local.get $r) (local.get $i))))
          (v128.load (i32.add (local.get $r2) (local.get $i)))))
      (br_if $l (i32.lt_u (local.tee $i (i32.add (local.get $i) (i32.const 16))) (global.get $bytes)))))

  ;; One side's squashed sums weighed: the sum over i of clamp(s[i], 0, 255)^2 * w[i], exactly, in 64 bits.
  ;;
  ;; clamp * w fits sixteen bits when |w| <= 128, which Kotlin checks before it uses this, and dot_i16x8_s then
  ;; multiplies by the clamp again and adds pairs into 32-bit lanes. A product is at most 255 * 255 * 128, so a lane
  ;; holds 258 of them; it is emptied into 64 bits every 64 vectors, 128 products, to keep well clear.
  (func $side (param $sums i32) (param $w i32) (result i64)
    (local $i i32) (local $stop i32) (local $v v128) (local $acc v128) (local $total v128)
    (loop $chunk
      (local.set $stop (i32.add (local.get $i) (i32.const 1024)))
      (if (i32.gt_u (local.get $stop) (global.get $bytes)) (then (local.set $stop (global.get $bytes))))
      (local.set $acc (v128.const i32x4 0 0 0 0))
      (loop $l
        (local.set $v
          (i16x8.min_s
            (i16x8.max_s (v128.load (i32.add (local.get $sums) (local.get $i))) (v128.const i16x8 0 0 0 0 0 0 0 0))
            (v128.const i16x8 255 255 255 255 255 255 255 255)))
        (local.set $acc
          (i32x4.add (local.get $acc)
            (i32x4.dot_i16x8_s
              (i16x8.mul (local.get $v) (v128.load (i32.add (local.get $w) (local.get $i))))
              (local.get $v))))
        (br_if $l (i32.lt_u (local.tee $i (i32.add (local.get $i) (i32.const 16))) (local.get $stop))))
      (local.set $total
        (i64x2.add (local.get $total)
          (i64x2.add (i64x2.extend_low_i32x4_s (local.get $acc)) (i64x2.extend_high_i32x4_s (local.get $acc)))))
      (br_if $chunk (i32.lt_u (local.get $i) (global.get $bytes))))
    (i64.add (i64x2.extract_lane 0 (local.get $total)) (i64x2.extract_lane 1 (local.get $total))))

  ;; Network.evaluate: the score in centipawns for the side whose sums are at $own.
  ;; ((sum / 255 + bias) * 400 / (255 * 64)).toInt(), in 64 bits as Kotlin's Long arithmetic has it.
  (func (export "evaluate") (param $own i32) (param $other i32) (param $bucket i32) (result i32)
    (local $w i32) (local $sum i64)
    (local.set $w (i32.add (global.get $outWeights) (i32.mul (local.get $bucket) (i32.shl (global.get $bytes) (i32.const 1)))))
    (local.set $sum
      (i64.add (call $side (local.get $own) (local.get $w))
               (call $side (local.get $other) (i32.add (local.get $w) (global.get $bytes)))))
    (i32.wrap_i64
      (i64.div_s
        (i64.mul
          (i64.add (i64.div_s (local.get $sum) (i64.const 255))
                   (i64.extend_i32_s
                     (i32.load16_s (i32.add (global.get $outBiases) (i32.shl (local.get $bucket) (i32.const 1))))))
          (i64.const 400))
        (i64.const 16320))))
)
