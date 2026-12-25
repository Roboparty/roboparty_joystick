// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.auth

import java.math.BigInteger
import java.security.MessageDigest

/**
 * 纯 JVM/Android 的 Ed25519 验签（RFC 8032），不依赖设备厂商的
 * KeyFactory("Ed25519") 支持，避免旧 Android ROM 缺少该算法提供者。
 */
object Ed25519Verify {
    private val P = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19))
    private val L = BigInteger.ONE.shiftLeft(252)
        .add(BigInteger("27742317777372353535851937790883648493"))
    private val D = BigInteger.valueOf(121665).negate()
        .multiply(BigInteger.valueOf(121666).modInverse(P)).mod(P)
    private val SQRT_M1 = BigInteger.valueOf(2).modPow(P.subtract(BigInteger.ONE).shiftRight(2), P)
    private val MASK_255 = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.ONE)
    private val ZERO = BigInteger.ZERO
    private val ONE = BigInteger.ONE

    private data class Point(val x: BigInteger, val y: BigInteger, val z: BigInteger, val t: BigInteger)

    private val IDENTITY = Point(ZERO, ONE, ONE, ZERO)
    private val BASE = Point(
        BigInteger("15112221349535400772501151409588531511454012693041857206046113283949847762202"),
        BigInteger("46316835694926478169428394003475163141307993866256225615783033603165251855960"),
        ONE,
        BigInteger.ZERO
    ).let { Point(it.x, it.y, it.z, it.x.multiply(it.y).mod(P)) }

    fun verify(publicKey: ByteArray, message: ByteArray, signature: ByteArray): Boolean {
        if (publicKey.size != 32 || signature.size != 64) return false
        return try {
            val a = decodePoint(publicKey) ?: return false
            val rBytes = signature.copyOfRange(0, 32)
            val r = decodePoint(rBytes) ?: return false
            val s = littleEndian(signature.copyOfRange(32, 64))
            if (s >= L) return false
            val h = littleEndian(
                MessageDigest.getInstance("SHA-512").digest(rBytes + publicKey + message)
            ).mod(L)
            val lhs = scalarMult(s, BASE)
            val rhs = add(r, scalarMult(h, a))
            pointsEqual(lhs, rhs)
        } catch (_: Exception) {
            false
        }
    }

    private fun decodePoint(encoded: ByteArray): Point? {
        if (encoded.size != 32) return null
        val sign = (encoded[31].toInt() and 0x80) != 0
        val y = littleEndian(encoded).and(MASK_255)
        if (y >= P) return null
        val y2 = y.multiply(y).mod(P)
        val u = y2.subtract(ONE).mod(P)
        val v = D.multiply(y2).add(ONE).mod(P)
        if (v.signum() == 0) return null
        val x2 = u.multiply(v.modInverse(P)).mod(P)
        var x = x2.modPow(P.add(BigInteger.valueOf(3)).shiftRight(3), P)
        if (x.multiply(x).subtract(x2).mod(P).signum() != 0) {
            x = x.multiply(SQRT_M1).mod(P)
        }
        if (x.multiply(x).subtract(x2).mod(P).signum() != 0) return null
        if (x.signum() == 0 && sign) return null
        if (x.testBit(0) != sign) x = P.subtract(x)
        return Point(x, y, ONE, x.multiply(y).mod(P))
    }

    private fun add(a: Point, b: Point): Point {
        val aa = a.y.subtract(a.x).multiply(b.y.subtract(b.x)).mod(P)
        val bb = a.y.add(a.x).multiply(b.y.add(b.x)).mod(P)
        val cc = BigInteger.valueOf(2).multiply(D).multiply(a.t).multiply(b.t).mod(P)
        val dd = BigInteger.valueOf(2).multiply(a.z).multiply(b.z).mod(P)
        val e = bb.subtract(aa).mod(P)
        val f = dd.subtract(cc).mod(P)
        val g = dd.add(cc).mod(P)
        val h = bb.add(aa).mod(P)
        return Point(
            e.multiply(f).mod(P),
            g.multiply(h).mod(P),
            f.multiply(g).mod(P),
            e.multiply(h).mod(P)
        )
    }

    private fun scalarMult(scalar: BigInteger, point: Point): Point {
        var result = IDENTITY
        var addend = point
        var n = scalar
        while (n.signum() > 0) {
            if (n.testBit(0)) result = add(result, addend)
            addend = add(addend, addend)
            n = n.shiftRight(1)
        }
        return result
    }

    private fun pointsEqual(a: Point, b: Point): Boolean =
        a.x.multiply(b.z).mod(P) == b.x.multiply(a.z).mod(P) &&
            a.y.multiply(b.z).mod(P) == b.y.multiply(a.z).mod(P)

    private fun littleEndian(bytes: ByteArray): BigInteger =
        BigInteger(1, bytes.reversedArray())
}
