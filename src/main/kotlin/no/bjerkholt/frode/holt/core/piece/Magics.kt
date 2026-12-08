/*
* This file is part of Holt, an UCI chess engine written in Kotlin.
*
* Copyright (c) 2026-2026. Frode Bjerkholt &lt;frode.bjerkholt@gmail.com&gt;.
*
* This program is free software: you can redistribute it and/or modify
* it under the terms of the GNU General Public License as published by
* the Free Software Foundation, either version 3 of the License, or
* (at your option) any later version.
*
* This program is distributed in the hope that it will be useful,
* but WITHOUT ANY WARRANTY; without even the implied warranty of
* MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
* GNU General Public License for more details.
*
* You should have received a copy of the GNU General Public License
* along with this program. If not, see &lt;https://www.gnu.org/licenses/&gt;.
*/
@file:OptIn(ExperimentalUnsignedTypes::class)

package no.bjerkholt.frode.holt.core.piece

/**
 * The magics of the rook and of the bishop, one a square from a1 to h8. They were found once, by the search that
 * `MagicTest` keeps, drawn from `Random(1)`, and are kept here so that the engine does not look for them at every
 * start, which took a third of a second. The test runs the search again and compares, so a changed mask or a changed
 * search shows up there, and its message gives the table to put here.
 */
internal object Magics {
    val ROOK: LongArray =
        ulongArrayOf(
                0x0200_1200_4100_8020uL, // a1
                0x2040_1000_4000_2000uL, // b1
                0x0700_2001_0040_0910uL, // c1
                0x8580_1588_0090_0080uL, // d1
                0x0600_2008_2200_4410uL, // e1
                0x0200_0802_001c_0330uL, // f1
                0x0080_0100_0200_0080uL, // g1
                0x4100_0880_4022_0100uL, // h1
                0x0400_8000_2080_4010uL, // a2
                0x3008_4000_5000_2005uL, // b2
                0x5042_8020_0180_1000uL, // c2
                0x0000_8010_0008_0080uL, // d2
                0x0110_8004_0008_0181uL, // e2
                0x0801_0008_0400_0300uL, // f2
                0x00a2_0002_0004_0801uL, // g2
                0x30a0_8000_5d00_0080uL, // h2
                0x8080_0040_4000_2000uL, // a3
                0x3410_0140_0020_0140uL, // b3
                0x8000_8880_1000_2000uL, // c3
                0x0400_2200_100a_0040uL, // d3
                0x0001_0100_0800_0411uL, // e3
                0x0082_0080_0204_0080uL, // f3
                0x0804_4400_0508_3016uL, // g3
                0x0802_0a00_0080_5104uL, // h3
                0x0082_2092_8000_4000uL, // a4
                0x0010_0446_4000_2000uL, // b4
                0x3200_4101_0010_2004uL, // c4
                0x4001_0025_0008_1000uL, // d4
                0x0188_0071_0004_8900uL, // e4
                0x0000_0408_0120_4010uL, // f4
                0x0005_0005_0016_0004uL, // g4
                0x0020_0052_0008_a401uL, // h4
                0x0804_8040_0280_0020uL, // a5
                0x1010_0240_0140_2000uL, // b5
                0x4060_0041_0100_1020uL, // c5
                0x0046_0008_1200_2340uL, // d5
                0x0088_0020_0404_0040uL, // e5
                0x8044_0008_0202_0010uL, // f5
                0x0080_1001_0400_4228uL, // g5
                0x2100_8020_c280_0100uL, // h5
                0x0001_0040_8001_0020uL, // a6
                0x2001_0082_0052_0020uL, // b6
                0x0500_1100_2001_0040uL, // c6
                0x100a_00a0_400a_0010uL, // d6
                0x0aa6_0020_040a_0010uL, // e6
                0x7801_2004_1008_0140uL, // f6
                0x2080_0100_0200_8080uL, // g6
                0x2400_1c04_9242_0011uL, // h6
                0x0483_6080_0840_0280uL, // a7
                0x1220_0030_0140_04c0uL, // b7
                0x0000_1100_2009_4300uL, // c7
                0x0204_1000_0900_2500uL, // d7
                0x0c24_0401_8108_0080uL, // e7
                0x000a_0010_0904_0200uL, // f7
                0x1401_0004_0200_0100uL, // g7
                0x0002_0091_1044_0200uL, // h7
                0x0802_00e0_8042_5902uL, // a8
                0x0845_0a00_8012_20c2uL, // b8
                0x0080_1009_2001_0441uL, // c8
                0x10a0_0804_1000_2101uL, // d8
                0x0002_0010_2004_0802uL, // e8
                0x0006_0054_1003_280auL, // f8
                0x0202_f101_9006_4804uL, // g8
                0x0000_40cc_0681_0062uL, // h8
            )
            .asLongArray()

    val BISHOP: LongArray =
        ulongArrayOf(
                0x0040_4418_0081_0110uL, // a1
                0x3002_140c_0404_4802uL, // b1
                0x0884_0800_9900_8010uL, // c1
                0x0004_0502_0200_2001uL, // d1
                0x8804_0420_000c_0600uL, // e1
                0x1001_1002_5000_0084uL, // f1
                0x4210_4202_2020_0400uL, // g1
                0x0081_4204_8888_4018uL, // h1
                0x0800_0821_0420_8208uL, // a2
                0x0040_0428_0084_0880uL, // b2
                0x0000_1204_0412_2002uL, // c2
                0x4804_4820_4450_4008uL, // d2
                0x0200_0110_4010_0c10uL, // e2
                0x0004_0082_2020_0010uL, // f2
                0x0850_8201_1002_1022uL, // g2
                0x9c30_0204_8218_0240uL, // h2
                0x00e8_0440_9041_8200uL, // a3
                0x0090_0220_0400_c085uL, // b3
                0x2012_0101_0413_0200uL, // c3
                0x0008_0240_8200_40a2uL, // d3
                0x1208_8004_00a0_4832uL, // e3
                0x0082_0104_8804_2a00uL, // f3
                0x0810_5024_0202_9000uL, // g3
                0x0000_8402_018a_8800uL, // h3
                0x00a0_2000_0809_0100uL, // a4
                0x2108_8280_0404_1800uL, // b4
                0x0004_1012_5103_0020uL, // c4
                0x0008_0800_2022_00a0uL, // d4
                0x0808_8400_0480_2008uL, // e4
                0x8110_0080_0840_5000uL, // f4
                0x0000_8200_c108_0230uL, // g4
                0x0841_0040_0022_0800uL, // h4
                0xa018_082a_0814_2040uL, // a5
                0x1081_0110_0188_9028uL, // b5
                0x0010_940a_0004_0800uL, // c5
                0x0800_0200_8018_0082uL, // d5
                0x0604_2002_0000_2080uL, // e5
                0x0010_0200_2022_1008uL, // f5
                0x0028_0214_0a70_8082uL, // g5
                0x0289_1409_04b4_2100uL, // h5
                0x0808_2882_1080_0800uL, // a6
                0x0c15_0110_0200_3101uL, // b6
                0x4002_0020_2804_4401uL, // c6
                0x0208_0020_9300_2804uL, // d6
                0x1900_2005_4240_4400uL, // e6
                0x0022_2010_4104_2080uL, // f6
                0x0050_4108_0880_0100uL, // g6
                0x0028_0810_8020_0083uL, // h6
                0x0900_5834_1008_0020uL, // a7
                0x0004_8608_0904_0000uL, // b7
                0x9010_002c_0248_0018uL, // c7
                0x0100_0090_8404_2421uL, // d7
                0x900d_0488_9024_0200uL, // e7
                0x0440_4820_0c14_2841uL, // f7
                0x2809_0208_0a04_0800uL, // g7
                0x0003_0828_0080_8010uL, // h7
                0x0881_2028_0444_2000uL, // a8
                0x0012_0280_8888_a010uL, // b8
                0x6084_0090_4c44_1010uL, // c8
                0x0900_1000_4020_8808uL, // d8
                0x2000_0000_1202_0200uL, // e8
                0x2941_9804_2810_0903uL, // f8
                0x04c0_0404_1054_0102uL, // g8
                0x0002_0208_0200_8a06uL, // h8
            )
            .asLongArray()
}
