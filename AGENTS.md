# Volt Vector (com.voltage.vector)

Android-приложение (Kotlin + Jetpack Compose, Material 3 / Material You) под брендом VOLTAGE — маршрутизатор и агрегатор VPN-подписок.

## Архитектура и ключевые компоненты
- **UI**: Jetpack Compose + Material 3 (Dynamic Color, Expressive motion), 5 вкладок (`Главная`, `Подписки`, `Маршруты`, `Анализ`, `Настройки`). Во вкладке `Анализ` — настраиваемая карточка «Сервисы» (ChatGPT, Claude, Gemini, Antigravity, Telegram, YouTube, GitHub, TikTok, WhatsApp + добавление/удаление своих сервисов) и проверка внешнего IP. При активном VPN оба чекера ходят через локальный SOCKS5 (`EXTRA_SOCKS_PORT`, `ATYP=DOMAINNAME`), минуя исключение пакета из TUN; для Gemini/Antigravity дополнительно проверяется страна выходного IP (`GOOGLE_AI_BLOCKED_COUNTRIES`).
- **Выбор сервера**: переключатель прямо на главном экране между инерционной дугой (`ServerArcCarousel.kt`) и списком (`ServerListCard.kt`), поиск серверов, живой таймер сессии и телеметрия скорости.
- **Подписки**: `SubscriptionParser.kt` (поддержка VLESS, VMess, Trojan, Shadowsocks, Hysteria2, TUIC, Base64, JSON-профили/массивы Xray с `remarks`, Clash YAML, заголовки `x-hwid` как в Happ; приоритет чистых URI-списков `v2rayNG`/`HiddifyNext` с фоллбэком на `Happ`, фильтр служебных тегов `bypass`/`bridge`/`cas-*`/`bsl`, 1 основной outbound на JSON-профиль и дедупликация).
- **Сетевое ядро (процесс `:vpn`)**:
  - `libsingbox.so` (`sing-box` v1.10.7) — проксирование, `urltest`-автовыбор лучшего узла, DoH DNS, маршрутизация доменов.
  - `libhev-socks5-tunnel.so` (`TProxyService.java`) — мост между Android TUN (`10.10.0.2`) и локальным SOCKS5. При выключенном IPv6 туннель перехватывает `::/0`, а `sing-box` блокирует IPv6, исключая утечки на dual-stack операторах.
  - `libciadpi.so` (ByeDPI) — локальный обход DPI (режимы `Авто-пул`, `Гибрид`, `ByeDPI`). В режимах `ByeDPI` и `Гибрид` `sing-box` стоит перед `ciadpi` (DoH DNS, блокировка QUIC `UDP:443` для YouTube/Discord, прочий UDP идёт `direct`, при сбое `sing-box` в режиме `ByeDPI` — прямой фоллбэк к `ciadpi`). Стратегия по умолчанию: `--disorder 1 --split 1+s --tlsrec 1+s` (legacy-пресеты с `--auto=torst` / `--oob 1` мигрируются автоматически).
- **Конфиг-билдер**: `SingBoxConfigBuilder.kt` (`socks-in`, `outbound: any -> dns_direct`, авто-обход адресов VPN-серверов в `direct`, блокировка `::/0` при выключенном IPv6, DoH `https://<ip>/dns-query` для известных DNS, `independent_cache`, блокировка QUIC для маршрутов `byedpi`, приоритет пользовательских `domainRules`, пресет `ads_block`, расширенный список доменов YouTube/Discord, конвертация Xray JSON, TUIC, подробные предупреждения о пропусках вроде `xhttp`).
- **Сертификаты TLS**: `VectorVpnService.kt` экспортирует корневые сертификаты из `AndroidCAStore` в `filesDir/android_ca_bundle.pem` и передаёт `SSL_CERT_FILE` / `SSL_CERT_DIR` в `sing-box` (необходимо для DoH и `urltest` при `CGO_ENABLED=0 GOOS=linux`).
- **Уведомления**: кнопка «Отключить» прямо в шторке Android, сохранение `EXTRA_CONNECTED_SINCE`.
- **Обновления**: встроенный загрузчик из GitHub Releases (`lMrVoltl/Vector`), подпись постоянным ключом `app/vector.p12`.

## Важные правила для сборки (.github/workflows/build.yml)
- НЕ удалять патч `src/hev-jni.c` (нейтрализация `JNI_OnLoad` и прямые экспорты `Java_com_voltage_vector_service_TProxyService_*`).
- НЕ удалять патчи `route/router.go` в `sing-box`:
  - `if !usePlatformDefaultInterfaceMonitor && needInterfaceMonitor {` и `} else if usePlatformDefaultInterfaceMonitor {` (предотвращает двойное закрытие `fd 3` в `sing-tun v0.4.6` netlink monitor);
  - пропуск `permission denied` при `networkMonitor.Start()` / `interfaceMonitor.Start()`.
- Собирать через `assembleRelease` с `app/vector.p12`, чтобы APK не лагал (R8) и обновлялся поверх установленного без конфликта подписи.
- Не использовать фиолетовые акценты в UI; придерживаться Material You (Dynamic Color) и плавных пружинящих анимаций.
