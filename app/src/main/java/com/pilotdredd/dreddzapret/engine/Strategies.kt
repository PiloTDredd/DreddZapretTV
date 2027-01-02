package com.pilotdredd.dreddzapret.engine

/**
 * Стратегии byedpi для YouTube. Порядок важен: автоподбор идёт сверху вниз
 * и берёт первую, на которой открылись все проверочные адреса.
 */
object Strategies {
    val list: List<String> = listOf(
        // Порядок — по логам пользователей на 02.01.2027: первый прошёл на 9 устройствах из 11, второй на 11 из 14.
        // Вариант МГТС прошёл только на 4 из 17 (сайт и API с ним молчали), но на МГТС пробивает кэш провайдера:
        // держим его третьим, чтобы до него доходил и короткий перебор
        "-d1 -s1+s -d2+s -s3+s -d6+s -s12+s -d14+s -s20+s -d24+s -s30+s -a1",
        "-d1 -s1+s -s3+s -s6+s -s9+s -s12+s -s15+s -s20+s -s30+s -a1",
        "-d9+s -q20+s -s25+s -t5 -a1 -At,r,s,c -r1+s -a1",
        "-d1 -s4 -d8 -s1+s -d5+s -s10+s -d20+s -a1",
        "-d1 -d3+s -s6+s -d9+s -s20+s -d25+s -s30+s -a1",
        "-o2 -d6+s -q5+hm -a1",
        "-d1 -s1+s -d3+s -s6+s -d9+s -s12+s -d15+s -s20+s -d25+s -s30+s -d35+s",
        "-r5+s -s25+s -a1 -At,r,s,c -s50 -r5+s -s50+s -a1",
        // Под ТСПУ Билайна и Ростелекома (декабрь 2026): там не помог ни один вариант ниже.
        // Фейковый ClientHello с чужим именем, MD5-подпись, разрыв TLS-записи, сброс SACK.
        // Не проверены у нас — ждём отзывов
        "-s1 -q1 -Y -At,r,s -f-1 -r1+s -At -d1 -s1+s -s5+s -s10+s -s15+s -s20+s -s30+s",
        "-f-1 -Qr -n vk.com -s1+s -d3+s -a1 -At,r,s -f-1 -S -Qr -n vk.com -r1+s -a1",
        "-o1 -d1 -r1+s -f-1 -S -Qr -n www.google.com -a1",
        "-q1+s -r1+s -f-1 -t4 -Qr -n vk.com -s5+s -a1",
        "-d1+s -f-1 -t6 -Qr,o -n ya.ru -r1+s -Y -a1",
        "-s1+s -f-1 -t8 -Qr -n mail.ru -d3+s -a1 -At,r,s -o1 -f-1 -t5 -Qr -n vk.com -r1+s",
        // Из отчётов пользователей и открытого списка ByeByeDPI (Билайн, Ростелеком и другие)
        "-o1 -a1 -r-5+se", // стандартная в ByeByeDPI
        "-o1 -s1+s -s3+s -s6+s -s9+s -s12+s -s15+s -s20+s -s30+s -a1",
        "-o1 -a1 -At,r,s,c -s1 -s5+s -s10+s -s15+s -s20+s -r1+s -a1 -At,r,s,c -s1 -s5+s -s10+s -s15+s -s20+s -a1",
        "-d1 -d3:5:3+s -r1+s -a1",
        "-s3:5:2+sm -f-200 -Qr -a1 -At,r,s,c -d1 -s4+sm -s8+sm -d10:3:4+sm -a1 -At,r,s,c -o2 -f-30 -At,r,s,c -Mh -r6+s -s2:7:2+sm -s16:6:3+sm -f-250 -a1 -At,r,s,c -s3+sm -s6+sm -s7+sm -q30+sm -a1",
        "-q2 -s4 -s3+s -r3+s -s5+s -s6+s -s7+s -s9+s -Mh,d,r -a1 -At,r,s,c -s2+s -r2+s -d4+s -d5+s -s6+s -s7+s -d8+s -a1",
        "-d1+s -s50+s -a1 -At,r,s,c -f20 -r2+s -a1 -At,r,s,c -d2 -s1+s -s5+s -s10+s -s15+s -s25+s -s35+s -s50+s -s60+s -a1",
        "-d1 -q2 -a1 -At,r,s,c -s5 -o1+s -d3+s -s6+s -d9+s -s12+s -d15+s -s20+s -d25+s -s30+s -d35+s -a1",
        "-q1+s -o5+s -s14+s -s29+s -s30+s -f-1 -S -a1",
        "-s4+s -r9+s -a1",
        "-q1 -r25+s -a1",
        // Дробление и перестановка — работают у многих провайдеров
        "-o1 -At,r,s -d1",
        "-s1+s -d3+s",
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

    /** Первый в списке. С ним же [Route] ищет адрес Google, который пускает на YouTube. */
    const val DEFAULT = "-d1 -s1+s -d2+s -s3+s -d6+s -s12+s -d14+s -s20+s -d24+s -s30+s -a1"
}
