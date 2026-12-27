package com.pilotdredd.dreddzapret.engine;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;

/**
 * Начало TLS 1.3 без системной библиотеки. До Android 10 системный SSLSocket умеет только TLS 1.2,
 * и проверка шла другим по размеру и составу ClientHello, чем у современных клиентов.
 * Отправляем обычный ClientHello TLS 1.3 (517 байт) и ждём ServerHello и первую зашифрованную
 * запись. Ключи не вычисляем и данные не расшифровываем: нужно знать только, доходит ли ответ.
 * Сертификат здесь не проверяется, поэтому использовать это можно только для проверки связи.
 */
final class TlsProbe {
    private TlsProbe() {}

    private static final SecureRandom RANDOM = new SecureRandom();
    /** Размер записи TLS вместе с заголовком. */
    static final int HELLO_SIZE = 517;

    /** Случайное поле HelloRetryRequest (RFC 8446, 4.1.3), первые 4 байта. */
    private static final int HRR = 0xCF21AD74;

    /** Описание ответа или исключение, если сервер не ответил как TLS. */
    static String handshake(Socket s, String host) throws IOException {
        s.getOutputStream().write(clientHello(host));
        s.getOutputStream().flush();
        DataInputStream in = new DataInputStream(s.getInputStream());
        boolean hello = false;
        for (int i = 0; i < 8; i++) {
            int type = in.readUnsignedByte();
            int major = in.readUnsignedByte();
            in.readUnsignedByte();
            int len = in.readUnsignedShort();
            if (major != 3 || len > 16384 + 256) throw new IOException("ответ не TLS");
            byte[] body = new byte[len];
            in.readFully(body);
            if (type == 21) throw new IOException("TLS alert " + (len > 1 ? body[1] & 0xFF : -1));
            if (type == 22 && !hello) {
                if (len < 10 || body[0] != 2) throw new IOException("нет ServerHello");
                hello = true;
                int random = ((body[6] & 0xFF) << 24) | ((body[7] & 0xFF) << 16) | ((body[8] & 0xFF) << 8) | (body[9] & 0xFF);
                if (random == HRR) return "TLS 1.3 (повтор ключа)";
            } else if (hello && type == 23) {
                return "TLS 1.3";
            } else if (hello && type == 22) {
                return "TLS 1.2";
            }
        }
        throw new IOException("нет данных после ServerHello");
    }

    static byte[] clientHello(String host) {
        byte[] random = new byte[32], session = new byte[32], key = new byte[32];
        RANDOM.nextBytes(random); RANDOM.nextBytes(session); RANDOM.nextBytes(key);
        byte[] name = host.getBytes(StandardCharsets.US_ASCII);

        Buf ext = new Buf();
        ext.ext(0, new Buf().u16(name.length + 3).u8(0).u16(name.length).raw(name));
        ext.ext(23, new Buf());                                   // extended_master_secret
        ext.ext(0xFF01, new Buf().u8(0));                         // renegotiation_info
        ext.ext(10, new Buf().u16(6).u16(29).u16(23).u16(24));    // x25519, P-256, P-384
        ext.ext(11, new Buf().u8(1).u8(0));
        ext.ext(5, new Buf().u8(1).u16(0).u16(0));                // status_request
        ext.ext(13, new Buf().u16(18).u16(0x0403).u16(0x0804).u16(0x0401).u16(0x0503).u16(0x0805)
            .u16(0x0501).u16(0x0806).u16(0x0601).u16(0x0201));
        ext.ext(51, new Buf().u16(36).u16(29).u16(32).raw(key));  // key_share
        ext.ext(45, new Buf().u8(1).u8(1));
        ext.ext(43, new Buf().u8(4).u16(0x0304).u16(0x0303));     // TLS 1.3, TLS 1.2

        int[] ciphers = {0x1301, 0x1302, 0x1303, 0xC02B, 0xC02C, 0xCCA9, 0xC02F, 0xC030, 0xCCA8,
            0xC009, 0xC00A, 0xC013, 0xC014, 0x009C, 0x009D, 0x002F, 0x0035};
        Buf body = new Buf().u16(0x0303).raw(random).u8(32).raw(session).u16(ciphers.length * 2);
        for (int c : ciphers) body.u16(c);
        body.u8(1).u8(0);

        // 5 — заголовок записи, 4 — заголовок рукопожатия, 2 — длина расширений, 4 — заголовок padding
        int pad = HELLO_SIZE - 5 - 4 - body.size() - 2 - ext.size() - 4;
        if (pad >= 0) ext.ext(21, new Buf().raw(new byte[pad]));
        body.u16(ext.size()).raw(ext.bytes());

        return new Buf().u8(22).u16(0x0301).u16(body.size() + 4)
            .u8(1).u8(body.size() >> 16).u16(body.size()).raw(body.bytes()).bytes();
    }

    private static final class Buf {
        private final ByteArrayOutputStream o = new ByteArrayOutputStream();
        Buf u8(int v) { o.write(v); return this; }
        Buf u16(int v) { o.write(v >> 8); o.write(v); return this; }
        Buf raw(byte[] b) { o.write(b, 0, b.length); return this; }
        Buf ext(int type, Buf b) { return u16(type).u16(b.size()).raw(b.bytes()); }
        int size() { return o.size(); }
        byte[] bytes() { return o.toByteArray(); }
    }
}
