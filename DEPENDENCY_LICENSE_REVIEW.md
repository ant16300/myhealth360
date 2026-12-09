# Аудит зависимостей — кандидат 2.0
Источник: Actions #153, артефакт license-review-evidence, ID 16338029163. Проверен releaseRuntimeClasspath и перечень файлов debug APK. Это предварительная проверка, не подтверждение соблюдения всех лицензий итогового релизного APK.

## Транзитивные зависимости, требующие отдельной атрибуции
| Компонент | Разрешённая версия | Предварительная лицензия / проверка |
|---|---|---|
| Guava | 31.1-android | Apache 2.0 |
| failureaccess | 1.0.1 | Apache 2.0 |
| listenablefuture | 9999.0-empty-to-avoid-conflict-with-guava | Apache 2.0, проверить пустой артефакт |
| JSR305 | 3.0.2 | POM указывает Apache 2.0; проверить также BSD-3-Clause в исходниках и JAR |
| checker-qual | 3.12.0 | MIT, получить точный текст с copyright |
| error_prone_annotations | 2.36.0 | Apache 2.0 |
| j2objc-annotations | 1.3 | Apache 2.0, проверить дополнительные уведомления |
| Okio / Okio JVM | 3.4.0 | Apache 2.0 |
| JetBrains annotations | 23.0.0 | Apache 2.0 |
| JSpecify | 1.0.0 | Apache 2.0 |
| Health Connect external protobuf / proto | см. releaseRuntimeClasspath | LICENSE.txt уже присутствуют в APK; сверить содержимое и NOTICE |

В отчёте Gradle обнаружено 137 уникальных координат group:artifact, включая BOM, варианты платформы и ограничения; это не количество исполняемых библиотек. Нативный инвентарь APK: androidx.graphics.path, datastore_shared_counter, jpeg, leptonica, pngx, tesseract; четыре ABI (arm64-v8a, armeabi-v7a, x86, x86_64). В APK есть шесть файлов licenses/ и два LICENSE.txt Health Connect.

## Дальнейшие действия до релиза
1. Получить точные LICENSE и NOTICE из фактически разрешённых AAR/JAR и закреплённых исходников, включая MIT для checker-qual и BSD для JSR305, если применимо.
2. Сверить атрибуцию Kotlin, AndroidX, protobuf, нативных компонентов и моделей; дополнить офлайн экран лицензий.
3. Повторить инвентаризацию после объединения веток Qwen и SQLCipher, если они пройдут тесты. Проверить новые лицензии и NOTICE.
4. Не считать этот отчёт завершённым правовым аудитом. Проверить финальный подписанный APK.

Ссылки для проверки:
https://central.sonatype.com/artifact/com.google.code.findbugs/jsr305/3.0.2
https://github.com/google/guava/tree/v31.1
https://github.com/typetools/checker-framework/tree/checker-framework-3.12.0
https://github.com/google/error-prone
https://github.com/google/j2objc
https://github.com/square/okio
https://github.com/JetBrains/java-annotations
https://github.com/jspecify/jspecify

## Дополнительный аудит SQLCipher 4.21.0

Официальная страница Community Edition подтверждает, что net.zetetic:sqlcipher-android:4.21.0 доступна без коммерческой подписки. BSD-style требует доступной пользователю атрибуции и полного текста лицензии; перечень интегрированных компонентов и применимых лицензий нужно сверить с конкретным AAR. До включения в финальный APK добавить точные тексты лицензий SQLCipher и криптографического провайдера, проверить NOTICE и отразить использование в офлайн-экране лицензий. Не подменять аудит лицензий проверкой работоспособности. Источники:
- https://www.zetetic.net/sqlcipher/sqlcipher-for-android-community/
- https://www.zetetic.net/sqlcipher/license/
- https://www.zetetic.net/sqlcipher/community/

Проверки чистой установки зашифрованного кандидата на AOSP API 26, 34, 36 (run 48419873927) успешны. Это техническая совместимость, а не правовое заключение. Внутренний лимит APK по решению автора — 200 МБ; веса моделей отдельно.

### LibTomCrypt: точный источник лицензии

Документация SQLCipher Android описывает LibTomCrypt как криптографический провайдер по умолчанию. В дереве исходников Android v4.21.0 зафиксированы подмодули `sqlcipher/libtomcrypt` @ `476a9579ae94f32b9ea9e2747bfb04b302370259` и `sqlcipher/sqlcipher` @ `367f8d64f4252a7c1dd478a56ebe4b31c66b1867`. Проверен файл LICENSE LibTomCrypt, Git blob `c4afbc6b5bc12b27358707f95de1407474ec67bd`; оригинал сохранён в `license-review/LibTomCrypt.txt`. Исходник предоставляет выбор условий, включая public domain. До выпуска подтвердить фактический провайдер именно в AAR посредством `PRAGMA cipher_provider` и `PRAGMA cipher_provider_version` на устройстве, затем добавить применимый текст в офлайн-экран. Нельзя считать проверку исходников доказательством состава бинарного пакета.

Источник: https://github.com/sqlcipher/libtomcrypt/blob/476a9579ae94f32b9ea9e2747bfb04b302370259/LICENSE

## Дополнительные подтверждённые результаты

Actions 48421995104: подписанный кандидат b821af2e51c1ed231f092bf6e6af53a5ab9edad8 — 53 978 386 байт (53,98 МБ), сертификаты совпадают с 1.7.5/1.7.6, обе установки обновления успешны, все проверенные arm64-v8a/x86_64 ELF PT_LOAD имеют выравнивание 16 КиБ. Actions 48421995108 (#167): обе инструментальные миграции успешны. Эти проверки не относятся к более позднему адаптеру Room и не подтверждают точность Qwen. Проект обновлённой политики находится в `review-drafts/PRIVACY-encrypted.md`; публиковать только после сверки с итоговым APK.

## Проверенные исходные тексты лицензий конкретных версий

- Checker-Qual-3.12.0.txt: https://github.com/typetools/checker-framework/blob/checker-framework-3.12.0/checker-qual/LICENSE.txt, git blob `9837c6b69fdabbf2aa312faf980aaa5610234618`.
- Guava-31.1.txt: https://github.com/google/guava/blob/v31.1/COPYING, git blob `d645695673349e3947e8e5ae42332d0ac3164cd7`.
- Error-Prone-2.36.0.txt: https://github.com/google/error-prone/blob/v2.36.0/COPYING, git blob `d645695673349e3947e8e5ae42332d0ac3164cd7`.
- JSpecify-1.0.0.txt: https://github.com/jspecify/jspecify/blob/v1.0.0/LICENSE, git blob `d645695673349e3947e8e5ae42332d0ac3164cd7`.

Checker Qual 3.12.0 использует MIT, требуется сохранять уведомление об авторских правах и условия лицензии. Три остальных проверенных текста совпадают с Apache 2.0; обязательные дополнительные NOTICE необходимо сверить отдельно. Это проверка тегов исходников, а не подтверждение фактического содержимого каждого разрешённого AAR/JAR. До выпуска перенести применимые уведомления в офлайн-перечень компонентов и проверить их в подписанном APK. Аудит ещё не завершён.

## Дополнительная сверка Health Connect и JSR305

Health Connect 1.1.0 (08.10.2025) опубликован без изменений относительно 1.1.0-rc03. Официальные release notes подтверждают переход на protobuf 4.28.2 начиная с 1.1.0-alpha10 (16.10.2024) для устранения CVE-2024-7254. Источник: https://developer.android.com/jetpack/androidx/releases/health-connect#1.1.0 . Конечная ревизия rc03 в ссылке Google Gitiles: 498142189ccc4299e3f4ad2b998a27686431272d. Запрос этого коммита через зеркало GitHub вернул 404; точная версия переупакованного protobuf в финальном JAR пока не подтверждена отдельно. Фактический JAR connect-client-external-protobuf:1.1.0, SHA-256 6f5418471228a80f16ba7de9c3e8f8c42c58238c0f49fd70d4b43ab187fce502, содержит BSD-текст без отдельной строки copyright. Сохранить его и оригинальную лицензию Protobuf с copyright Google; не заявлять завершённую сверку точной версии.

JSR305 3.0.2: фактический JAR SHA-256 766ad2a0783f2687962c8ad74ceecc38a28b9f72a2d085ee438b7813e928d0c7, POM 19889dbdf1b254b2601a5ee645b8147a974644882297684c798afe5d63d78dfe указывает Apache 2.0, а исходный FindBugs документ LICENSE-jsr305.txt (blob cccbf442821fa5beb8a10fe539e7937137b75ae2) указывает New BSD для reference implementation. Точный исходный документ сохранён в license-review/JSR305-FindBugs.txt. Нужно сопоставить исходные copyright notices с конкретным бинарным артефактом; не считать BSD-атрибуцию достаточной без этого. https://central.sonatype.com/artifact/com.google.code.findbugs/jsr305/3.0.2 ; https://github.com/findbugsproject/findbugs/blob/master/findbugs/licenses/LICENSE-jsr305.txt
