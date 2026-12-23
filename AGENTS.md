# Volt Vector (com.voltage.vector)

Android-приложение (Kotlin + Jetpack Compose, Material You) под брендом VOLTAGE — маршрутизатор и агрегатор VPN-подписок.

## Архитектура и ключевые компоненты
- **UI**: Jetpack Compose + Material 3 (Dynamic Color), 5 вкладок (Главная, Подписки, Маршруты, Анализ, Настройки).
- **Выбор сервера**: переключатель прямо на главном экране между инерционной дугой (`ServerArcCarousel.kt`) и списком (`ServerListCard.kt`).
- **Подписки**: `SubscriptionParser.kt` (поддержка VLESS, VMess, Trojan, Shadowsocks, Hysteria2, TUIC, Base64, JSON, Clash YAML, заголовки `x-hwid` как в Happ).
- **Сетевое ядро (процесс `:vpn`)**:
  - `libsingbox.so` (`sing-box` v1.10.7) — проксирование, `urltest`-автовыбор лучшего узла, маршрутизация доменов.
  - `libhev-socks5-tunnel.so` (`TProxyService.java`) — мост между Android TUN (`10.10.0.2`) и локальным SOCKS5.
  - `libciadpi.so` (ByeDPI) — локальный обход DPI на `127.0.0.1:1080` (режимы `Авто-пул`, `Гибрид`, `ByeDPI`).
- **Конфиг-билдер**: `SingBoxConfigBuilder.kt` (использует `socks-in`, правило `outbound: any -> dns_direct` для избежания DNS-петли).
- **Обновления**: встроенный загрузчик из GitHub Releases (`lMrVoltl/Vector`), подпись постоянным ключом `app/vector.p12`.

## Важные правила для сборки (.github/workflows/build.yml)
- НЕ удалять патч `src/hev-jni.c` (нейтрализация `JNI_OnLoad` и прямые экспорты `Java_com_voltage_vector_service_TProxyService_*`).
- НЕ удалять патч `route/router.go` в `sing-box` (пропуск `permission denied` на Android netlink monitor).
- Собирать через `assembleRelease` с `app/vector.p12`, чтобы APK не лагал (R8) и обновлялся поверх установленного без конфликта подписи.
- Не использовать фиолетовые акценты в UI; придерживаться Material You (Dynamic Color) и плавных пружинящих анимаций.
