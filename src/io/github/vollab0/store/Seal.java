package io.github.vollab0.store;

import java.math.BigInteger;
import java.security.SecureRandom;
import java.util.Arrays;

/**
 * Encrypts a secret so that only GitHub can read it: the "sealed box" of libsodium, which its API asks for
 * (X25519, XSalsa20 and Poly1305, with a nonce from BLAKE2b). The sender's key is random and used once.
 */
final class Seal {
    private static final BigInteger P = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19));
    private Seal() {}

    static byte[] seal(byte[] message, byte[] to) {
        byte[] once = new byte[32];
        new SecureRandom().nextBytes(once);
        return seal(message, to, once);
    }

    static byte[] seal(byte[] message, byte[] to, byte[] once) {
        if (to.length != 32) throw new IllegalArgumentException("Key");
        byte[] base = new byte[32]; base[0] = 9;
        byte[] mine = x25519(once, base), shared = x25519(once, to);
        if (Arrays.equals(shared, new byte[32])) throw new IllegalArgumentException("Weak key");
        byte[] both = Arrays.copyOf(mine, 64);
        System.arraycopy(to, 0, both, 32, 32);
        byte[] nonce = blake2b(both, 24);
        byte[] key = hsalsa(hsalsa(shared, new byte[16]), nonce); // the box's key, then the one for this nonce
        byte[] stream = new byte[32 + message.length];
        System.arraycopy(message, 0, stream, 32, message.length);
        salsa(stream, key, Arrays.copyOfRange(nonce, 16, 24));
        byte[] text = Arrays.copyOfRange(stream, 32, stream.length), mac = poly1305(text, Arrays.copyOf(stream, 32));
        byte[] out = new byte[48 + text.length];
        System.arraycopy(mine, 0, out, 0, 32); System.arraycopy(mac, 0, out, 32, 16); System.arraycopy(text, 0, out, 48, text.length);
        return out;
    }

    static byte[] x25519(byte[] secret, byte[] point) {
        byte[] k = secret.clone(), u = point.clone();
        k[0] &= (byte) 248; k[31] &= 127; k[31] |= 64; u[31] &= 127;
        BigInteger x1 = little(u, 0, 32).mod(P), x2 = BigInteger.ONE, z2 = BigInteger.ZERO, x3 = x1, z3 = BigInteger.ONE, a24 = BigInteger.valueOf(121665);
        int swap = 0;
        for (int t = 254; t >= 0; t--) {
            int bit = k[t >> 3] >> (t & 7) & 1;
            if (swap != bit) { BigInteger s = x2; x2 = x3; x3 = s; s = z2; z2 = z3; z3 = s; }
            swap = bit;
            BigInteger a = x2.add(z2), b = x2.subtract(z2), aa = a.multiply(a).mod(P), bb = b.multiply(b).mod(P), e = aa.subtract(bb);
            BigInteger da = x3.subtract(z3).multiply(a).mod(P), cb = x3.add(z3).multiply(b).mod(P);
            x3 = da.add(cb).pow(2).mod(P); z3 = x1.multiply(da.subtract(cb).pow(2)).mod(P);
            x2 = aa.multiply(bb).mod(P); z2 = e.multiply(aa.add(a24.multiply(e))).mod(P);
        }
        if (swap == 1) { x2 = x3; z2 = z3; }
        return bytes(x2.multiply(z2.modPow(P.subtract(BigInteger.valueOf(2)), P)).mod(P), 32);
    }

    private static int[] block(byte[] key, byte[] in) {
        int[] x = new int[16];
        x[0] = 0x61707865; x[5] = 0x3320646e; x[10] = 0x79622d32; x[15] = 0x6b206574;
        for (int i = 0; i < 4; i++) { x[1 + i] = word(key, 4 * i); x[11 + i] = word(key, 16 + 4 * i); x[6 + i] = word(in, 4 * i); }
        return x;
    }

    private static void rounds(int[] x) {
        for (int i = 0; i < 10; i++) {
            quarter(x, 0, 4, 8, 12); quarter(x, 5, 9, 13, 1); quarter(x, 10, 14, 2, 6); quarter(x, 15, 3, 7, 11);
            quarter(x, 0, 1, 2, 3); quarter(x, 5, 6, 7, 4); quarter(x, 10, 11, 8, 9); quarter(x, 15, 12, 13, 14);
        }
    }

    private static void quarter(int[] x, int a, int b, int c, int d) {
        x[b] ^= Integer.rotateLeft(x[a] + x[d], 7); x[c] ^= Integer.rotateLeft(x[b] + x[a], 9);
        x[d] ^= Integer.rotateLeft(x[c] + x[b], 13); x[a] ^= Integer.rotateLeft(x[d] + x[c], 18);
    }

    private static byte[] hsalsa(byte[] key, byte[] in) {
        int[] x = block(key, in);
        rounds(x);
        byte[] out = new byte[32];
        int[] pick = {0, 5, 10, 15, 6, 7, 8, 9};
        for (int i = 0; i < 8; i++) put(out, 4 * i, x[pick[i]]);
        return out;
    }

    private static void salsa(byte[] data, byte[] key, byte[] nonce) {
        byte[] in = Arrays.copyOf(nonce, 16), pad = new byte[64];
        for (int at = 0, n = 0; at < data.length; at += 64, n++) {
            put(in, 8, n);
            int[] start = block(key, in), x = start.clone();
            rounds(x);
            for (int i = 0; i < 16; i++) put(pad, 4 * i, x[i] + start[i]);
            for (int i = 0; i < 64 && at + i < data.length; i++) data[at + i] ^= pad[i];
        }
    }

    private static byte[] poly1305(byte[] m, byte[] key) {
        byte[] r = Arrays.copyOf(key, 16);
        for (int i : new int[]{3, 7, 11, 15}) r[i] &= 15;
        for (int i : new int[]{4, 8, 12}) r[i] &= (byte) 252;
        BigInteger p = BigInteger.ONE.shiftLeft(130).subtract(BigInteger.valueOf(5)), rr = little(r, 0, 16), a = BigInteger.ZERO;
        for (int i = 0; i < m.length; i += 16) {
            int n = Math.min(16, m.length - i);
            a = a.add(little(m, i, n)).add(BigInteger.ONE.shiftLeft(8 * n)).multiply(rr).mod(p);
        }
        return bytes(a.add(little(key, 16, 16)), 16);
    }

    private static final long[] IV = {0x6a09e667f3bcc908L, 0xbb67ae8584caa73bL, 0x3c6ef372fe94f82bL, 0xa54ff53a5f1d36f1L, 0x510e527fade682d1L, 0x9b05688c2b3e6c1fL, 0x1f83d9abfb41bd6bL, 0x5be0cd19137e2179L};
    private static final String SIGMA = "0123456789abcdefea489fd61c02b753b8c052fdae3671947931dcbe265a40f8905724afe1bc683d"
            + "2c6a0b834d75fe19c51fed4a0763928bdb7ec13950f4862a6fe9b308c2d714a5a2847615fb9e3cd0"; // ten orders of sixteen words

    /** BLAKE2b without a key, for messages of at most one block. */
    static byte[] blake2b(byte[] m, int size) {
        if (m.length > 128) throw new IllegalArgumentException("Too long");
        long[] w = new long[16], h = IV.clone(), v = new long[16];
        for (int i = 0; i < m.length; i++) w[i / 8] |= (m[i] & 255L) << 8 * (i % 8);
        h[0] ^= 0x01010000 ^ size;
        System.arraycopy(h, 0, v, 0, 8); System.arraycopy(IV, 0, v, 8, 8);
        v[12] ^= m.length; v[14] = ~v[14];
        for (int i = 0; i < 12; i++) {
            int s = i % 10 * 16;
            for (int k = 0; k < 8; k++) {
                int a = k % 4, b = 4 + (k < 4 ? a : (a + 1) % 4), c = 8 + (k < 4 ? a : (a + 2) % 4), d = 12 + (k < 4 ? a : (a + 3) % 4);
                v[a] += v[b] + w[Character.digit(SIGMA.charAt(s + 2 * k), 16)]; v[d] = Long.rotateRight(v[d] ^ v[a], 32);
                v[c] += v[d]; v[b] = Long.rotateRight(v[b] ^ v[c], 24);
                v[a] += v[b] + w[Character.digit(SIGMA.charAt(s + 2 * k + 1), 16)]; v[d] = Long.rotateRight(v[d] ^ v[a], 16);
                v[c] += v[d]; v[b] = Long.rotateRight(v[b] ^ v[c], 63);
            }
        }
        byte[] out = new byte[size];
        for (int i = 0; i < size; i++) out[i] = (byte) ((h[i / 8] ^ v[i / 8] ^ v[i / 8 + 8]) >>> 8 * (i % 8));
        return out;
    }

    private static int word(byte[] b, int i) { return b[i] & 255 | (b[i + 1] & 255) << 8 | (b[i + 2] & 255) << 16 | b[i + 3] << 24; }
    private static void put(byte[] b, int i, int v) { for (int k = 0; k < 4; k++) b[i + k] = (byte) (v >>> 8 * k); }

    private static BigInteger little(byte[] b, int from, int n) {
        byte[] r = new byte[n];
        for (int i = 0; i < n; i++) r[i] = b[from + n - 1 - i];
        return new BigInteger(1, r);
    }

    private static byte[] bytes(BigInteger v, int n) {
        byte[] out = new byte[n];
        for (int i = 0; i < n; i++) out[i] = v.shiftRight(8 * i).byteValue();
        return out;
    }
}
