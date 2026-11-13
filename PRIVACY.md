# Privacy policy

Finance Controller keeps all of your data on your own devices.

- **No accounts and no servers.** The app has no backend. It does not send your records, settings or usage data anywhere.
- **No analytics, ads or crash reporting.** No third-party tracking libraries are included.
- **Encrypted storage.** Records are stored in an SQLCipher database. Its key is random and wrapped by a key kept in the
  Android Keystore, so it cannot be read by other apps or copied off the device. Android backups are disabled.
- **Bank notifications (optional).** With notification access granted, the text of notifications from banking apps is
  parsed on the device to suggest a record. Only the amount, merchant and balance are kept in the prompt. The last five
  notifications that could not be recognised are stored on the device so you can see why; you can clear them in
  **More › Automation**. Nothing leaves the device.
- **Local sync (optional).** After you pair two devices with a QR code, they exchange encrypted changes (AES-256-GCM with
  the shared key) directly over your Wi-Fi network. Traffic is bound to the Wi-Fi interface and never goes through the
  internet or a VPN.
- **Camera.** Used only to scan the pairing QR code; no images are stored.
- **Export.** The monthly Markdown export is written only to a file you choose.

Uninstalling the app deletes all of its data.

---

# Политика конфиденциальности

Finance Controller хранит все данные только на ваших устройствах.

- **Нет аккаунтов и серверов.** Приложение никуда не отправляет записи, настройки или данные об использовании.
- **Нет аналитики, рекламы и отчётов о сбоях.** Сторонние трекеры не используются.
- **Шифрование.** Записи хранятся в базе SQLCipher; ключ случайный и защищён ключом из Android Keystore.
  Резервное копирование Android отключено.
- **Уведомления банков (по желанию).** С доступом к уведомлениям текст уведомлений банковских приложений разбирается
  на устройстве. Последние пять нераспознанных уведомлений хранятся на устройстве, их можно удалить в
  **Ещё › Автоматизация**. Ничего не покидает устройство.
- **Синхронизация (по желанию).** Связанные по QR-коду устройства обмениваются зашифрованными изменениями напрямую
  по Wi-Fi, без интернета и VPN.
- **Камера** используется только для сканирования QR-кода.

При удалении приложения удаляются все его данные.
