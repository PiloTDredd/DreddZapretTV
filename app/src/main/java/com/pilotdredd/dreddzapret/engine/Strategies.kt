package com.pilotdredd.dreddzapret.engine

/**
 * Стратегии byedpi для YouTube. Порядок важен: автоподбор идёт сверху вниз
 * и берёт первую, на которой открылись все проверочные адреса.
 */
object Strategies {
    val list: List<String> = listOf(
        // Проверены на МГТС (12.12.2026): пробивают видео (кэш Google у провайдера)
        "-d9+s -q20+s -s25+s -t5 -a1 -At,r,s,c -r1+s -a1",
        "-d1 -s1+s -s3+s -s6+s -s9+s -s12+s -s15+s -s20+s -s30+s -a1",
        "-o2 -d6+s -q5+hm -a1",
        "-d1 -s1+s -d3+s -s6+s -d9+s -s12+s -d15+s -s20+s -d25+s -s30+s -d35+s",
        "-r5+s -s25+s -a1 -At,r,s,c -s50 -r5+s -s50+s -a1",
        // Дробление и перестановка — работают у многих провайдеров
        "-o1 -At,r,s -d1",
        "-s1+s -d3+s",
        "-d1 -s1+s -d2+s -s3+s -d6+s -s12+s -d14+s -s20+s -d24+s -s30+s -a1",
        "-o1 -d1 -s5+s -s10+s -s15+s -s20+s -r1+s",
        "-d1",
        "-d1+s",
        "-s1 -q1",
        "-o1 -r1+s",
        // Фейки (TTL подбирается под расстояние до фильтра)
        "-f-1 -t3 -Qr",
        "-f-1 -t5 -Qr",
        "-f-1 -t6 -Qr -n www.google.com",
        "-d1 -f-1 -t4 -r1+s",
    )

    const val DEFAULT = "-d9+s -q20+s -s25+s -t5 -a1 -At,r,s,c -r1+s -a1"
}
