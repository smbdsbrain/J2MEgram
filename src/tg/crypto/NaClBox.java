/*
 * Copyright (c) 2014-present Tom Zhou <appnet.link@gmail.com>
 * MIT license. See third_party/tweetnacl for the upstream revision and license.
 */
package tg.crypto;

/** The crypto_box_easy subset of TweetNaCl, with explicit per-message nonces. */
public final class NaClBox
{
    private static final byte[] ZERO = new byte[16];
    private static final long[] _121665 = { 0xdb41, 1, 0, 0, 0, 0, 0, 0,
                                          0, 0, 0, 0, 0, 0, 0, 0 };
    private final byte[] sharedKey = new byte[32];

    public NaClBox(byte[] peerPublic, byte[] privateKey)
    {
        if (peerPublic.length != 32 || privateKey.length != 32)
        {
            throw new IllegalArgumentException("NaCl key length");
        }
        byte[] sharedPoint = new byte[32];
        try
        {
            crypto_scalarmult(sharedPoint, privateKey, peerPublic);
            int any = 0;
            for (int i = 0; i < sharedPoint.length; i++) { any |= sharedPoint[i]; }
            if (any == 0) { throw new IllegalArgumentException("Invalid NaCl peer"); }
            crypto_core_hsalsa20(sharedKey, ZERO, sharedPoint, sigma);
        }
        finally { erase(sharedPoint); }
    }

    public byte[] seal(byte[] nonce, byte[] plain)
    {
        if (nonce.length != 24) { throw new IllegalArgumentException("NaCl nonce length"); }
        byte[] padded = new byte[plain.length + 32];
        try
        {
            System.arraycopy(plain, 0, padded, 32, plain.length);
            crypto_secretbox(padded, padded, padded.length, nonce, sharedKey);
            byte[] wire = new byte[plain.length + 16];
            System.arraycopy(padded, 16, wire, 0, wire.length);
            return wire;
        }
        finally { erase(padded); }
    }

    /** Return null if the authenticated ciphertext cannot be opened. */
    public byte[] open(byte[] nonce, byte[] wire, int offset, int length)
    {
        if (nonce.length != 24 || offset < 0 || length < 16 || offset > wire.length - length)
        {
            return null;
        }
        byte[] padded = new byte[length + 16];
        try
        {
            System.arraycopy(wire, offset, padded, 16, length);
            if (crypto_secretbox_open(padded, padded, padded.length, nonce, sharedKey) != 0)
            {
                return null;
            }
            byte[] plain = new byte[length - 16];
            System.arraycopy(padded, 32, plain, 0, plain.length);
            return plain;
        }
        finally { erase(padded); }
    }

    public void wipe() { erase(sharedKey); }

    private static void erase(byte[] bytes)
    {
        for (int i = 0; i < bytes.length; i++) { bytes[i] = 0; }
    }

    // Upstream XSalsa20, Poly1305 and X25519 arithmetic.
    private static int L32(int x, int c)
    {
        return (x << c) | ((x&0xffffffff) >>> (32 - c));
    }

    private static int ld32(byte [] x, final int xoff, final int xlen)
    {
        int u =       (x[3+xoff]&0xff);
        u =    (u<<8)|(x[2+xoff]&0xff);
        u =    (u<<8)|(x[1+xoff]&0xff);
        return (u<<8)|(x[0+xoff]&0xff);
    }

    private static void st32(byte [] x, final int xoff, final int xlen, int u)
    {
        int i;
        for (i = 0; i < 4; i ++) { x[i+xoff] = (byte)(u&0xff); u >>>= 8; }
    }

    private static int vn(
            byte [] x, final int xoff, final int xlen,
            byte [] y, final int yoff, final int ylen,
            int n)
    {
        int i,d = 0;
        for (i = 0; i < n; i ++) d |= (x[i+xoff]^y[i+yoff]) & 0xff;
        return (1 & ((d - 1) >>> 8)) - 1;
    }

    private static int crypto_verify_16(
            byte [] x, final int xoff, final int xlen,
            byte [] y, final int yoff, final int ylen)
    {
        return vn(x,xoff,xlen,y,yoff,ylen,16);
    }

    private static void core(byte [] out, byte [] in, byte [] k, byte [] c, int h)
    {
        int [] w = new int[16], x = new int[16], y = new int[16], t = new int[4];
        int i,j,m;

        for (i = 0; i < 4; i ++) {
            x[5*i]  = ld32(c,  4*i,    4);
            x[1+i]  = ld32(k,  4*i,    4);
            x[6+i]  = ld32(in, 4*i,    4);
            x[11+i] = ld32(k,  16+4*i, 4);
        }

        for (i = 0; i < 16; i ++) y[i] = x[i];

        for (i = 0; i < 20; i ++) {
            for (j = 0; j < 4; j ++) {
                for (m = 0; m < 4; m ++) t[m] = x[(5*j+4*m)%16];
                t[1] ^= L32(t[0]+t[3], 7);
                t[2] ^= L32(t[1]+t[0], 9);
                t[3] ^= L32(t[2]+t[1],13);
                t[0] ^= L32(t[3]+t[2],18);
                for (m = 0; m < 4; m ++) w[4*j+(j+m)%4] = t[m];
            }
            for (m = 0; m < 16; m ++) x[m] = w[m];
        }

        if (h != 0) {
            for (i = 0; i < 16; i ++) x[i] += y[i];
            for (i = 0; i < 4; i ++) {
                x[5*i] -= ld32(c, 4*i, 4);
                x[6+i] -= ld32(in, 4*i, 4);
            }
            for (i = 0; i < 4; i ++) {
                st32(out, 4*i, 4, x[5*i]);
                st32(out, 16+4*i, 4, x[6+i]);
            }
        } else
            for (i = 0; i < 16; i ++) st32(out, 4*i, 4, x[i] + y[i]);

    }

    private static int crypto_core_salsa20(byte [] out, byte [] in, byte [] k, byte [] c)
    {
        core(out,in,k,c,0);

        return 0;
    }

    private static int crypto_core_hsalsa20(byte [] out, byte [] in, byte [] k, byte [] c)
    {
        core(out,in,k,c,1);

        return 0;
    }

    private static final byte[] sigma = { 101, 120, 112, 97, 110, 100, 32, 51, 50, 45, 98, 121, 116, 101, 32, 107 };

    private static int crypto_stream_salsa20_xor(byte [] c, byte [] m, long b, byte [] n,final int noff,final int nlen, byte [] k)
    {
        byte[] z = new byte[16], x = new byte[64];
        int u,i;
        if (0==b) return 0;

        for (i = 0; i < 16; i ++) z[i] = 0;
        for (i = 0; i < 8; i ++) z[i] = n[i+noff];

        int coffset = 0;
        int moffset = 0;
        while (b >= 64) {
            crypto_core_salsa20(x,z,k,sigma);
            for (i = 0; i < 64; i ++) c[i+coffset] = (byte) (((m!=null?m[i+moffset]:0) ^ x[i]) & 0xff);
            u = 1;
            for (i = 8;i < 16;++i) {
                u += (int) (z[i]&0xff);
                z[i] = (byte) (u&0xff);
                u >>>= 8;
            }
            b -= 64;
            coffset += 64;
            if (m!=null) moffset += 64;
        }
        if (b!=0) {
            crypto_core_salsa20(x,z,k,sigma);
            for (i = 0; i < b; i ++) c[i+coffset] = (byte) (((m!=null?m[i+moffset]:0) ^ x[i]) & 0xff);
        }
        return 0;
    }

    private static int crypto_stream_salsa20(byte [] c, long d, byte [] n,final int noff,final int nlen, byte [] k)
    {
        return crypto_stream_salsa20_xor(c,null,d, n,noff,nlen, k);
    }

    private static int crypto_stream(byte [] c, long d, byte [] n, byte [] k)
    {
        byte[] s = new byte[32];
        crypto_core_hsalsa20(s,n,k,sigma);
        return crypto_stream_salsa20(c,d, n,16,n.length-16, s);
    }

    private static int crypto_stream_xor(byte []c,byte []m,long d,byte []n,byte []k)
    {
        byte[] s = new byte[32];
        crypto_core_hsalsa20(s,n,k,sigma);
        return crypto_stream_salsa20_xor(c,m,d, n,16,n.length-16, s);
    }

    /*
    * Port of Andrew Moon's Poly1305-donna-16. Public domain.
    * https://github.com/floodyberry/poly1305-donna
    */
    private static final class poly1305 {

        private byte[] buffer;
        private int[] r;
        private int[] h;
        private int[] pad;
        private int leftover;
        private int fin;

        public poly1305(byte [] key) {
            this.buffer = new byte[16];
            this.r = new int[10];
            this.h = new int[10];
            this.pad = new int[8];
            this.leftover = 0;
            this.fin = 0;

            int t0, t1, t2, t3, t4, t5, t6, t7;

            t0 = key[ 0] & 0xff | (key[ 1] & 0xff) << 8; this.r[0] = ( t0                     ) & 0x1fff;
            t1 = key[ 2] & 0xff | (key[ 3] & 0xff) << 8; this.r[1] = ((t0 >>> 13) | (t1 <<  3)) & 0x1fff;
            t2 = key[ 4] & 0xff | (key[ 5] & 0xff) << 8; this.r[2] = ((t1 >>> 10) | (t2 <<  6)) & 0x1f03;
            t3 = key[ 6] & 0xff | (key[ 7] & 0xff) << 8; this.r[3] = ((t2 >>>  7) | (t3 <<  9)) & 0x1fff;
            t4 = key[ 8] & 0xff | (key[ 9] & 0xff) << 8; this.r[4] = ((t3 >>>  4) | (t4 << 12)) & 0x00ff;
            this.r[5] = ((t4 >>>  1)) & 0x1ffe;
            t5 = key[10] & 0xff | (key[11] & 0xff) << 8; this.r[6] = ((t4 >>> 14) | (t5 <<  2)) & 0x1fff;
            t6 = key[12] & 0xff | (key[13] & 0xff) << 8; this.r[7] = ((t5 >>> 11) | (t6 <<  5)) & 0x1f81;
            t7 = key[14] & 0xff | (key[15] & 0xff) << 8; this.r[8] = ((t6 >>>  8) | (t7 <<  8)) & 0x1fff;
            this.r[9] = ((t7 >>>  5)) & 0x007f;

            this.pad[0] = key[16] & 0xff | (key[17] & 0xff) << 8;
            this.pad[1] = key[18] & 0xff | (key[19] & 0xff) << 8;
            this.pad[2] = key[20] & 0xff | (key[21] & 0xff) << 8;
            this.pad[3] = key[22] & 0xff | (key[23] & 0xff) << 8;
            this.pad[4] = key[24] & 0xff | (key[25] & 0xff) << 8;
            this.pad[5] = key[26] & 0xff | (key[27] & 0xff) << 8;
            this.pad[6] = key[28] & 0xff | (key[29] & 0xff) << 8;
            this.pad[7] = key[30] & 0xff | (key[31] & 0xff) << 8;
        }

        public poly1305 blocks(byte [] m, int mpos, int bytes) {
            int hibit = this.fin!=0 ? 0 : (1 << 11);
            int t0, t1, t2, t3, t4, t5, t6, t7, c;
            int d0, d1, d2, d3, d4, d5, d6, d7, d8, d9;

            int     h0 = this.h[0],
                    h1 = this.h[1],
                    h2 = this.h[2],
                    h3 = this.h[3],
                    h4 = this.h[4],
                    h5 = this.h[5],
                    h6 = this.h[6],
                    h7 = this.h[7],
                    h8 = this.h[8],
                    h9 = this.h[9];

            int     r0 = this.r[0],
                    r1 = this.r[1],
                    r2 = this.r[2],
                    r3 = this.r[3],
                    r4 = this.r[4],
                    r5 = this.r[5],
                    r6 = this.r[6],
                    r7 = this.r[7],
                    r8 = this.r[8],
                    r9 = this.r[9];

            while (bytes >= 16) {
                t0 = m[mpos+ 0] & 0xff | (m[mpos+ 1] & 0xff) << 8; h0 += ( t0                     ) & 0x1fff;
                t1 = m[mpos+ 2] & 0xff | (m[mpos+ 3] & 0xff) << 8; h1 += ((t0 >>> 13) | (t1 <<  3)) & 0x1fff;
                t2 = m[mpos+ 4] & 0xff | (m[mpos+ 5] & 0xff) << 8; h2 += ((t1 >>> 10) | (t2 <<  6)) & 0x1fff;
                t3 = m[mpos+ 6] & 0xff | (m[mpos+ 7] & 0xff) << 8; h3 += ((t2 >>>  7) | (t3 <<  9)) & 0x1fff;
                t4 = m[mpos+ 8] & 0xff | (m[mpos+ 9] & 0xff) << 8; h4 += ((t3 >>>  4) | (t4 << 12)) & 0x1fff;
                h5 += ((t4 >>>  1)) & 0x1fff;
                t5 = m[mpos+10] & 0xff | (m[mpos+11] & 0xff) << 8; h6 += ((t4 >>> 14) | (t5 <<  2)) & 0x1fff;
                t6 = m[mpos+12] & 0xff | (m[mpos+13] & 0xff) << 8; h7 += ((t5 >>> 11) | (t6 <<  5)) & 0x1fff;
                t7 = m[mpos+14] & 0xff | (m[mpos+15] & 0xff) << 8; h8 += ((t6 >>>  8) | (t7 <<  8)) & 0x1fff;
                h9 += ((t7 >>> 5)) | hibit;

                c = 0;

                d0 = c;
                d0 += h0 * r0;
                d0 += h1 * (5 * r9);
                d0 += h2 * (5 * r8);
                d0 += h3 * (5 * r7);
                d0 += h4 * (5 * r6);
                c = (d0 >>> 13); d0 &= 0x1fff;
                d0 += h5 * (5 * r5);
                d0 += h6 * (5 * r4);
                d0 += h7 * (5 * r3);
                d0 += h8 * (5 * r2);
                d0 += h9 * (5 * r1);
                c += (d0 >>> 13); d0 &= 0x1fff;

                d1 = c;
                d1 += h0 * r1;
                d1 += h1 * r0;
                d1 += h2 * (5 * r9);
                d1 += h3 * (5 * r8);
                d1 += h4 * (5 * r7);
                c = (d1 >>> 13); d1 &= 0x1fff;
                d1 += h5 * (5 * r6);
                d1 += h6 * (5 * r5);
                d1 += h7 * (5 * r4);
                d1 += h8 * (5 * r3);
                d1 += h9 * (5 * r2);
                c += (d1 >>> 13); d1 &= 0x1fff;

                d2 = c;
                d2 += h0 * r2;
                d2 += h1 * r1;
                d2 += h2 * r0;
                d2 += h3 * (5 * r9);
                d2 += h4 * (5 * r8);
                c = (d2 >>> 13); d2 &= 0x1fff;
                d2 += h5 * (5 * r7);
                d2 += h6 * (5 * r6);
                d2 += h7 * (5 * r5);
                d2 += h8 * (5 * r4);
                d2 += h9 * (5 * r3);
                c += (d2 >>> 13); d2 &= 0x1fff;

                d3 = c;
                d3 += h0 * r3;
                d3 += h1 * r2;
                d3 += h2 * r1;
                d3 += h3 * r0;
                d3 += h4 * (5 * r9);
                c = (d3 >>> 13); d3 &= 0x1fff;
                d3 += h5 * (5 * r8);
                d3 += h6 * (5 * r7);
                d3 += h7 * (5 * r6);
                d3 += h8 * (5 * r5);
                d3 += h9 * (5 * r4);
                c += (d3 >>> 13); d3 &= 0x1fff;

                d4 = c;
                d4 += h0 * r4;
                d4 += h1 * r3;
                d4 += h2 * r2;
                d4 += h3 * r1;
                d4 += h4 * r0;
                c = (d4 >>> 13); d4 &= 0x1fff;
                d4 += h5 * (5 * r9);
                d4 += h6 * (5 * r8);
                d4 += h7 * (5 * r7);
                d4 += h8 * (5 * r6);
                d4 += h9 * (5 * r5);
                c += (d4 >>> 13); d4 &= 0x1fff;

                d5 = c;
                d5 += h0 * r5;
                d5 += h1 * r4;
                d5 += h2 * r3;
                d5 += h3 * r2;
                d5 += h4 * r1;
                c = (d5 >>> 13); d5 &= 0x1fff;
                d5 += h5 * r0;
                d5 += h6 * (5 * r9);
                d5 += h7 * (5 * r8);
                d5 += h8 * (5 * r7);
                d5 += h9 * (5 * r6);
                c += (d5 >>> 13); d5 &= 0x1fff;

                d6 = c;
                d6 += h0 * r6;
                d6 += h1 * r5;
                d6 += h2 * r4;
                d6 += h3 * r3;
                d6 += h4 * r2;
                c = (d6 >>> 13); d6 &= 0x1fff;
                d6 += h5 * r1;
                d6 += h6 * r0;
                d6 += h7 * (5 * r9);
                d6 += h8 * (5 * r8);
                d6 += h9 * (5 * r7);
                c += (d6 >>> 13); d6 &= 0x1fff;

                d7 = c;
                d7 += h0 * r7;
                d7 += h1 * r6;
                d7 += h2 * r5;
                d7 += h3 * r4;
                d7 += h4 * r3;
                c = (d7 >>> 13); d7 &= 0x1fff;
                d7 += h5 * r2;
                d7 += h6 * r1;
                d7 += h7 * r0;
                d7 += h8 * (5 * r9);
                d7 += h9 * (5 * r8);
                c += (d7 >>> 13); d7 &= 0x1fff;

                d8 = c;
                d8 += h0 * r8;
                d8 += h1 * r7;
                d8 += h2 * r6;
                d8 += h3 * r5;
                d8 += h4 * r4;
                c = (d8 >>> 13); d8 &= 0x1fff;
                d8 += h5 * r3;
                d8 += h6 * r2;
                d8 += h7 * r1;
                d8 += h8 * r0;
                d8 += h9 * (5 * r9);
                c += (d8 >>> 13); d8 &= 0x1fff;

                d9 = c;
                d9 += h0 * r9;
                d9 += h1 * r8;
                d9 += h2 * r7;
                d9 += h3 * r6;
                d9 += h4 * r5;
                c = (d9 >>> 13); d9 &= 0x1fff;
                d9 += h5 * r4;
                d9 += h6 * r3;
                d9 += h7 * r2;
                d9 += h8 * r1;
                d9 += h9 * r0;
                c += (d9 >>> 13); d9 &= 0x1fff;

                c = (((c << 2) + c)) | 0;
                c = (c + d0) | 0;
                d0 = c & 0x1fff;
                c = (c >>> 13);
                d1 += c;

                h0 = d0;
                h1 = d1;
                h2 = d2;
                h3 = d3;
                h4 = d4;
                h5 = d5;
                h6 = d6;
                h7 = d7;
                h8 = d8;
                h9 = d9;

                mpos += 16;
                bytes -= 16;
            }
            this.h[0] = h0;
            this.h[1] = h1;
            this.h[2] = h2;
            this.h[3] = h3;
            this.h[4] = h4;
            this.h[5] = h5;
            this.h[6] = h6;
            this.h[7] = h7;
            this.h[8] = h8;
            this.h[9] = h9;

            return this;
        }

        public poly1305 finish(byte [] mac, int macpos) {
            int [] g = new int[10];
            int c, mask, f, i;

            if (this.leftover != 0) {
                i = this.leftover;
                this.buffer[i++] = 1;
                for (; i < 16; i++) this.buffer[i] = 0;
                this.fin = 1;
                this.blocks(this.buffer, 0, 16);
            }

            c = this.h[1] >>> 13;
            this.h[1] &= 0x1fff;
            for (i = 2; i < 10; i++) {
                this.h[i] += c;
                c = this.h[i] >>> 13;
                this.h[i] &= 0x1fff;
            }
            this.h[0] += (c * 5);
            c = this.h[0] >>> 13;
            this.h[0] &= 0x1fff;
            this.h[1] += c;
            c = this.h[1] >>> 13;
            this.h[1] &= 0x1fff;
            this.h[2] += c;

            g[0] = this.h[0] + 5;
            c = g[0] >>> 13;
            g[0] &= 0x1fff;
            for (i = 1; i < 10; i++) {
                g[i] = this.h[i] + c;
                c = g[i] >>> 13;
                g[i] &= 0x1fff;
            }
            g[9] -= (1 << 13); g[9] &= 0xffff;

            mask = (g[9] >>> ((2 * 8) - 1)) - 1; mask &= 0xffff;
            for (i = 0; i < 10; i++) g[i] &= mask;
            mask = ~mask;
            for (i = 0; i < 10; i++) this.h[i] = (this.h[i] & mask) | g[i];

            this.h[0] = ((this.h[0]       ) | (this.h[1] << 13)                    ) & 0xffff;
            this.h[1] = ((this.h[1] >>>  3) | (this.h[2] << 10)                    ) & 0xffff;
            this.h[2] = ((this.h[2] >>>  6) | (this.h[3] <<  7)                    ) & 0xffff;
            this.h[3] = ((this.h[3] >>>  9) | (this.h[4] <<  4)                    ) & 0xffff;
            this.h[4] = ((this.h[4] >>> 12) | (this.h[5] <<  1) | (this.h[6] << 14)) & 0xffff;
            this.h[5] = ((this.h[6] >>>  2) | (this.h[7] << 11)                    ) & 0xffff;
            this.h[6] = ((this.h[7] >>>  5) | (this.h[8] <<  8)                    ) & 0xffff;
            this.h[7] = ((this.h[8] >>>  8) | (this.h[9] <<  5)                    ) & 0xffff;

            f = this.h[0] + this.pad[0];
            this.h[0] = f & 0xffff;
            for (i = 1; i < 8; i++) {
                f = (((this.h[i] + this.pad[i]) | 0) + (f >>> 16)) | 0;
                this.h[i] = f & 0xffff;
            }

            mac[macpos+ 0] = (byte) ((this.h[0] >>> 0) & 0xff);
            mac[macpos+ 1] = (byte) ((this.h[0] >>> 8) & 0xff);
            mac[macpos+ 2] = (byte) ((this.h[1] >>> 0) & 0xff);
            mac[macpos+ 3] = (byte) ((this.h[1] >>> 8) & 0xff);
            mac[macpos+ 4] = (byte) ((this.h[2] >>> 0) & 0xff);
            mac[macpos+ 5] = (byte) ((this.h[2] >>> 8) & 0xff);
            mac[macpos+ 6] = (byte) ((this.h[3] >>> 0) & 0xff);
            mac[macpos+ 7] = (byte) ((this.h[3] >>> 8) & 0xff);
            mac[macpos+ 8] = (byte) ((this.h[4] >>> 0) & 0xff);
            mac[macpos+ 9] = (byte) ((this.h[4] >>> 8) & 0xff);
            mac[macpos+10] = (byte) ((this.h[5] >>> 0) & 0xff);
            mac[macpos+11] = (byte) ((this.h[5] >>> 8) & 0xff);
            mac[macpos+12] = (byte) ((this.h[6] >>> 0) & 0xff);
            mac[macpos+13] = (byte) ((this.h[6] >>> 8) & 0xff);
            mac[macpos+14] = (byte) ((this.h[7] >>> 0) & 0xff);
            mac[macpos+15] = (byte) ((this.h[7] >>> 8) & 0xff);

            return this;
        }

        public poly1305 update(byte [] m, int mpos, int bytes) {
            int i, want;

            if (this.leftover != 0) {
                want = (16 - this.leftover);
                if (want > bytes)
                    want = bytes;
                for (i = 0; i < want; i++)
                    this.buffer[this.leftover + i] = m[mpos+i];
                bytes -= want;
                mpos += want;
                this.leftover += want;
                if (this.leftover < 16)
                    return this;
                this.blocks(buffer, 0, 16);
                this.leftover = 0;
            }

            if (bytes >= 16) {
                want = bytes - (bytes % 16);
                this.blocks(m, mpos, want);
                mpos += want;
                bytes -= want;
            }

            if (bytes != 0) {
                for (i = 0; i < bytes; i++)
                    this.buffer[this.leftover + i] = m[mpos+i];
                this.leftover += bytes;
            }

            return this;
        }

    }

    private static int crypto_onetimeauth(
            byte[] out,final int outpos,final int outlen,
            byte[] m,final int mpos,final int mlen,
            int n,
            byte [] k)
    {
        poly1305 s = new poly1305(k);
        s.update(m, mpos, n);
        s.finish(out, outpos);

        return 0;
    }

    private static int crypto_onetimeauth_verify(
            byte[] h,final int hoff,final int hlen,
            byte[] m,final int moff,final int mlen,
            int n,
            byte [] k)
    {
        byte[] x = new byte[16];
        crypto_onetimeauth(x,0,x.length, m,moff,mlen, n,k);
        return crypto_verify_16(h,hoff,hlen, x,0,x.length);
    }

    private static int crypto_secretbox(byte [] c, byte [] m, int d, byte [] n, byte [] k)
    {

        if (d < 32) return -1;

        crypto_stream_xor(c,m,d,n,k);
        crypto_onetimeauth(c,16,c.length-16, c,32,c.length-32, d - 32, c);

        return 0;
    }

    private static int crypto_secretbox_open(byte []m,byte []c,int d,byte []n,byte []k)
    {
        byte[] x = new byte[32];

        if (d < 32) return -1;

        crypto_stream(x,32,n,k);
        if (crypto_onetimeauth_verify(c,16,16, c,32,c.length-32, d-32, x) != 0) return -1;
        crypto_stream_xor(m,c,d,n,k);

        return 0;
    }

    private static void car25519(long [] o,final int ooff,final int olen)
    {
        int i;
        long c;

        for (i = 0; i < 16; i ++) {
            o[i+ooff] += (1L<<16);

            c = o[i+ooff]>>16;

            o[(i+1)*((i<15) ? 1 : 0)+ooff] += c-1+37*(c-1)*((i==15) ? 1 : 0);

            o[i+ooff] -= (c<<16);
        }

    }

    private static void sel25519(
            long[] p,final int poff,final int plen,
            long[] q,final int qoff,final int qlen,
            int b)
    {
        int i;
        long t,c=~(b-1);

        for (i = 0; i < 16; i ++) {
            t = c & (p[i+poff] ^ q[i+qoff]);
            p[i+poff] ^= t;
            q[i+qoff] ^= t;
        }

    }

    private static void pack25519(byte [] o, long [] n,final int noff,final int nlen)
    {
        int i,j,b;
        long [] m = new long[16], t = new long[16];

        for (i = 0; i < 16; i ++) t[i] = n[i+noff];

        car25519(t,0,t.length);
        car25519(t,0,t.length);
        car25519(t,0,t.length);

        for (j = 0; j < 2; j ++) {
            m[0]=t[0]-0xffed;

            for(i=1;i<15;i++) {
                m[i]=t[i]-0xffff-((m[i-1] >> 16)&1);
                m[i-1]&=0xffff;
            }

            m[15]=t[15]-0x7fff-((m[14] >> 16)&1);
            b=(int) ((m[15] >> 16)&1);
            m[14]&=0xffff;

            sel25519(t,0,t.length, m,0,m.length, 1-b);
        }

        for (i = 0; i < 16; i ++) {
            o[2*i]=(byte) (t[i]&0xff);
            o[2*i+1]=(byte) (t[i] >> 8);
        }

    }

    private static void unpack25519(long [] o, byte [] n)
    {
        int i;

        for (i = 0; i < 16; i ++) o[i]=(n[2*i]&0xff)+((long)((n[2*i+1]<<8)&0xffff));

        o[15]&=0x7fff;

    }

    private static void A(
            long [] o,final int ooff,final int olen,
            long [] a,final int aoff,final int alen,
            long [] b,final int boff,final int blen)
    {
        int i;
        for (i = 0; i < 16; i ++) o[i+ooff] = a[i+aoff] + b[i+boff];
    }

    private static void Z(
            long [] o,final int ooff,final int olen,
            long [] a,final int aoff,final int alen,
            long [] b,final int boff,final int blen)
    {
        int i;
        for (i = 0; i < 16; i ++) o[i+ooff] = a[i+aoff] - b[i+boff];
    }

    private static void M(
            long [] o,final int ooff,final int olen,
            long [] a,final int aoff,final int alen,
            long [] b,final int boff,final int blen)
    {
        int i,j;
        long [] t = new long[31];

        for (i = 0; i < 31; i ++) t[i]=0;

        for (i = 0; i < 16; i ++) for (j = 0; j < 16; j ++) t[i+j]+=a[i+aoff]*b[j+boff];

        for (i = 0; i < 15; i ++) t[i]+=38*t[i+16];

        for (i = 0; i < 16; i ++) o[i+ooff]=t[i];

        car25519(o,ooff,olen);
        car25519(o,ooff,olen);

    }

    private static void S(
            long [] o,final int ooff,final int olen,
            long [] a,final int aoff,final int alen)
    {
        M(o,ooff,olen, a,aoff,alen, a,aoff,alen);
    }

    private static void inv25519(
            long [] o,final int ooff,final int olen,
            long [] i,final int ioff,final int ilen)
    {
        long [] c = new long[16];
        int a;

        for (a = 0; a < 16; a ++) c[a]=i[a+ioff];

        for(a=253;a>=0;a--) {
            S(c,0,c.length, c,0,c.length);
            if(a!=2&&a!=4) M(c,0,c.length, c,0,c.length, i,ioff,ilen);
        }

        for (a = 0; a < 16; a ++) o[a+ooff] = c[a];

    }

    private static int crypto_scalarmult(byte []q,byte []n,byte []p)
    {
        byte[] z = new byte[32];
        long[] x = new long[80];
        int r,i;

        long [] a = new long[16], b = new long[16], c = new long[16],
                d = new long[16], e = new long[16], f = new long[16];

        for (i = 0; i < 31; i ++) z[i]=n[i];

        z[31]=(byte) (((n[31]&127)|64) & 0xff);
        z[0]&=248;

        unpack25519(x,p);

        for (i = 0; i < 16; i ++) {
            b[i]=x[i];
            d[i]=a[i]=c[i]=0;
        }
        a[0]=d[0]=1;

        for(i=254;i>=0;--i) {
            r=(z[i>>>3]>>>(i&7))&1;
            sel25519(a,0,a.length, b,0,b.length, r);
            sel25519(c,0,c.length, d,0,d.length, r);
            A(e,0,e.length, a,0,a.length, c,0,c.length);
            Z(a,0,a.length, a,0,a.length, c,0,c.length);
            A(c,0,c.length, b,0,b.length, d,0,d.length);
            Z(b,0,b.length, b,0,b.length, d,0,d.length);
            S(d,0,d.length, e,0,e.length);
            S(f,0,f.length, a,0,a.length);
            M(a,0,a.length, c,0,c.length, a,0,a.length);
            M(c,0,c.length, b,0,b.length, e,0,e.length);
            A(e,0,e.length, a,0,a.length, c,0,c.length);
            Z(a,0,a.length, a,0,a.length, c,0,c.length);
            S(b,0,b.length, a,0,a.length);
            Z(c,0,c.length, d,0,d.length, f,0,f.length);
            M(a,0,a.length, c,0,c.length, _121665,0,_121665.length);
            A(a,0,a.length, a,0,a.length, d,0,d.length);
            M(c,0,c.length, c,0,c.length, a,0,a.length);
            M(a,0,a.length, d,0,d.length, f,0,f.length);
            M(d,0,d.length, b,0,b.length, x,0,x.length);
            S(b,0,b.length, e,0,e.length);
            sel25519(a,0,a.length, b,0,b.length, r);
            sel25519(c,0,c.length, d,0,d.length, r);
        }

        for (i = 0; i < 16; i ++) {
            x[i+16]=a[i];
            x[i+32]=c[i];
            x[i+48]=b[i];
            x[i+64]=d[i];
        }

        inv25519(x, 32, x.length-32, x, 32, x.length-32);

        M(x,16,x.length-16, x,16,x.length-16, x,32,x.length-32);

        pack25519(q, x,16,x.length-16);

        return 0;
    }
}
