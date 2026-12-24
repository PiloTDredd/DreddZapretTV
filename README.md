<p align="center">
  <img src="docs/icon.png" width="96" alt="DreddZapret TV">
</p>

<h1 align="center">DreddZapret TV</h1>
<p align="center"><b>by PiloTDredd</b></p>
<p align="center">YouTube на телевизоре без тормозов — одна кнопка на Android TV</p>

<p align="center">
<a href="https://github.com/PiloTDredd/DreddZapretTV/releases/latest"><img src="https://img.shields.io/github/v/release/PiloTDredd/DreddZapretTV?style=flat-square&label=version&color=ff8a1f" alt="Version"></a>
<a href="https://github.com/PiloTDredd/DreddZapretTV/releases"><img src="https://img.shields.io/github/downloads/PiloTDredd/DreddZapretTV/total?style=flat-square&label=downloads&color=16a34a" alt="Downloads"></a>
<img src="https://img.shields.io/badge/Android%20TV-7.0%2B-3ddc84?style=flat-square&logo=android&logoColor=white" alt="Android TV 7.0+">
<a href="LICENSE"><img src="https://img.shields.io/github/license/PiloTDredd/DreddZapretTV?style=flat-square&color=64748b" alt="MIT"></a>
</p>

<p align="center">
<a href="https://github.com/PiloTDredd/DreddZapretTV/releases/latest/download/DreddZapretTV.apk"><b>⬇️ Скачать DreddZapretTV.apk</b></a>
</p>

<p align="center"><img src="docs/tv-main.png" alt="DreddZapret TV на телевизоре" width="820"></p>

---

**DreddZapret TV** — приложение для Android TV и ТВ-приставок, которое возвращает YouTube на телевизор.
Нажал «Включить» — приложение само подобрало настройку под твоего провайдера, примерно за 30 секунд, — и YouTube снова грузит, вплоть до 4K.

**Бесплатно навсегда** — без подписок, пробных периодов и рекламы в самом приложении. Открытый код, APK собирается из исходников на GitHub.

Есть версия и для компьютера: [DreddZapret для Windows](https://github.com/PiloTDredd/DreddZapret) — Discord, YouTube и Telegram.

## Возможности

- **Одна кнопка** — большая «Включить», удобно нажимать пультом.
- **⚡ Автоподбор** — при первом включении сам перебирает варианты и оставляет тот, с которым у твоего провайдера открываются YouTube и его видеосерверы. «Подобрать заново» — если провайдер что-то поменял.
- **Только YouTube** — обход работает только для приложений YouTube, остальные приложения на телевизоре (онлайн-кинотеатры, браузер, игры) работают как обычно.
- **4K** — проверено на Xiaomi Mi Box: 3840×2160, 60 кадров, ~98 Мбит/с.
- **Обновления** — приложение само проверяет новые версии на GitHub и предлагает «Обновить»; настройки сохраняются.
- **Новогоднее настроение** — с 1 декабря по 15 января на экране идёт снег и висит гирлянда 🎄

**Какие приложения ускоряет:** YouTube для ТВ, YouTube, YouTube Music, YouTube Kids, SmartTube, ReVanced.

### DreddZapret TV 2.0.1

- Исправлено долгое автоперебирание вариантов, когда YouTube и видеосерверы доступны, а один адрес кэша Google не отвечает.
- Исправлено обнаружение YouTube, SmartTube, ReVanced и RVX по приложениям, доступным в меню телевизора. Это помогает на приставках, где у клиента нестандартное имя пакета.
- Подбор проверяет видеокэш Google, назначенный провайдером, чтобы не считать доступность чужого кэша доказательством работы видео.
- Исправлена проверка «Частного DNS» на Android 8 и 8.1.

## Как установить на телевизор

Нужен телевизор или приставка с **Android TV 7.0 или новее** (Xiaomi Mi Box, Mi TV Stick, TCL, Sony, Philips с Android TV, Google TV и т.п.).
Google Play такие приложения не пропускает, поэтому ставим APK с GitHub — это стандартно для Android TV.

### Способ 1: через флешку (самый простой)

1. На компьютере скачай файл [`DreddZapretTV.apk`](https://github.com/PiloTDredd/DreddZapretTV/releases/latest/download/DreddZapretTV.apk) и скинь его на флешку.
2. Вставь флешку в телевизор или приставку.
3. Открой флешку файловым менеджером на ТВ. Если его нет — поставь из Google Play, например **File Commander** или **X-plore**.
4. Запусти `DreddZapretTV.apk`. Если Android скажет, что установка из неизвестных источников запрещена, — нажми «Настройки», **разреши установку для файлового менеджера** и вернись назад.
5. Нажми **«Установить»**, затем **«Открыть»**.

### Способ 2: через приложение «Downloader»

1. На телевизоре открой **Google Play** и установи приложение **Downloader** (by AFTVnews).
2. Открой Downloader и введи адрес:
   ```
   github.com/PiloTDredd/DreddZapretTV/releases/latest/download/DreddZapretTV.apk
   ```
3. Нажми «Go» — файл скачается, и Android предложит установку. Если попросит — **разреши установку для Downloader**.
4. Нажми **«Установить»**, затем **«Открыть»**.

### Способ 3: с телефона через «Send Files to TV»

1. Поставь приложение **Send Files to TV** и на телефон, и на телевизор (оба — из Google Play).
2. На телефоне скачай [`DreddZapretTV.apk`](https://github.com/PiloTDredd/DreddZapretTV/releases/latest/download/DreddZapretTV.apk).
3. На телевизоре открой Send Files to TV → «Receive», на телефоне → «Send» → выбери скачанный файл.
4. На телевизоре открой полученный файл и установи (если попросит — разреши установку из неизвестных источников).

## Первый запуск

1. Открой **DreddZapret TV** (иконка с оранжевой «D» в списке приложений).
2. Нажми **«Включить»** — начнётся подбор: обычно около 30 секунд, у «сложных» провайдеров — до нескольких минут. На экране видно, какой вариант пробуется.
3. Android спросит **«Разрешить подключение?»** — нажми **ОК**. Это системный запрос, без него приложение не может пропускать трафик YouTube через себя.
4. Загорится зелёное **«Работает»** — открывай YouTube 🎉

В следующий раз подбора уже не будет: «Включить» — и сразу работает.

> **Важно:** если на телевизоре включён другой VPN — выключи его, на Android одновременно работает только один.

## Вопросы

**Это VPN? Мой трафик куда-то уходит?**
Нет. Приложение использует системный «VPN-режим» Android только как способ пропустить трафик YouTube через себя, но никуда его не отправляет: всё обрабатывается прямо на твоей приставке, никаких серверов. И только для приложений YouTube — остальные приложения его не замечают.

**YouTube будет без рекламы?**
Нет. «Без рекламы» — это про само DreddZapret TV: в нём нет рекламы. Рекламу внутри YouTube приложение не убирает — оно только возвращает YouTube нормальную скорость.

**Чем это отличается от ByeByeDPI / GoodbyeDPI?**
Внутри тот же движок, что у ByeByeDPI, — [byedpi](https://github.com/hufrea/byedpi). Разница в том, что настраивать ничего не нужно:
- **Сам подбирает настройку** под провайдера: проверяет на настоящих адресах YouTube — сайт, видео и превью — и оставляет рабочий вариант. В ByeByeDPI строку стратегии надо искать и вписывать руками.
- **Сделано под телевизор:** одна кнопка, управление пультом, лог отправляется на телефон по QR.
- **Только YouTube:** остальные приложения на телевизоре (кинотеатры, браузер) не трогает.
- **Сам обновляется** с GitHub.

GoodbyeDPI — программа для Windows, на телевизор её не поставить. Для компьютера есть наш [DreddZapret для Windows](https://github.com/PiloTDredd/DreddZapret).

**А чем SmartTube не устраивает?**
SmartTube — это другое приложение YouTube, его провайдер замедляет точно так же. DreddZapret TV — не замена SmartTube, а обход замедления: с ним быстрее работают и SmartTube, и обычный YouTube.

**А на LG (webOS), Samsung (Tizen), Toshiba/Hisense (VIDAA)?**
Пока нет: на эти телевизоры нельзя поставить такое приложение. Думаем над версией для роутера — тогда заработает на любом телевизоре в доме.

**Это безопасно?**
Код полностью открыт — можно посмотреть, что делает каждая строчка. Скачивай только отсюда, с GitHub: [PiloTDredd/DreddZapretTV](https://github.com/PiloTDredd/DreddZapretTV/releases). Если кто-то раздаёт «DreddZapret TV» в другом месте — это не мы.

**Почему не в Google Play?**
Google Play и RuStore не пропускают такие приложения. Обновления приходят сами: приложение предложит «Обновить», когда выйдет новая версия.

**Не заработало / YouTube всё равно тормозит**
- Нажми «Подобрать заново».
- Выключи другие VPN на телевизоре.
- Перезапусти приложение YouTube.
- Если «Подобрать заново» говорит «Готово», а YouTube пишет «нет сети», — проверь, не включён ли в настройках сети **«Частный DNS»** с адресом сервера: выключи его или поставь «Автоматически».
- Не помогло — включи обход, открой YouTube на пару минут, потом «Лог» → **«Отправить лог»** → наведи камеру телефона на QR → «Скопировать лог». Пришли его в [issue](https://github.com/PiloTDredd/DreddZapretTV/issues) вместе с моделью телевизора/приставки, провайдером и городом. По этим данным улучшаем подбор.

**Работает на Android-телефоне?**
Приложение ставится и на телефоны с Android 7+, но пока оно сделано и проверено для телевизоров. Версию для телефонов допиливаем.

**После перезагрузки телевизора надо включать заново?**
Пока да — открой приложение и нажми «Включить». Автозапуск — в планах.

**Как удалить?**
Настройки → Приложения → DreddZapret TV → Удалить. Ничего лишнего на устройстве не остаётся.

## Поддержать

DreddZapret TV бесплатный. Если помог — можно угостить автора кофе ☕ (QR-код есть прямо на экране приложения):
**[pay.cloudtips.ru/p/129557e1](https://pay.cloudtips.ru/p/129557e1)**

## Для разработчиков

Kotlin + Jetpack Compose, один APK для ТВ и телефонов. Внутри — `VpnService` только для приложений YouTube, локальный туннель и DPI-движок, собранные из исходников через NDK.

```bash
git clone --recursive https://github.com/PiloTDredd/DreddZapretTV
cd DreddZapretTV
bash tools/build-native.sh      # движки под armeabi-v7a, arm64-v8a, x86_64 (нужен Android NDK)
./gradlew assembleDebug
```

## Благодарности

Движок, на котором работает приложение (открытый код, лицензия MIT):
- [byedpi](https://github.com/hufrea/byedpi) — hufrea
- [hev-socks5-tunnel](https://github.com/heiher/hev-socks5-tunnel) — heiher

Полные тексты лицензий — в [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

## Лицензия

[MIT](LICENSE) © PiloTDredd
