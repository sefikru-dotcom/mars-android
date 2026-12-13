# Правила для потребителей библиотеки: применяются к коду приложения-хоста
# при minify. Публичный API модуля — ru.mars.vag.*; всё, что вызывается из
# хоста напрямую (VagCore, сервисы, protocol), должно остаться.
-keep class ru.mars.vag.** { *; }

# usb-serial-for-android определяет драйверы по имени класса через рефлексию
# в UsbSerialProber; без keep proguard вырежет неиспользуемые драйверы.
-keep class com.hoho.android.usbserial.driver.** { *; }
