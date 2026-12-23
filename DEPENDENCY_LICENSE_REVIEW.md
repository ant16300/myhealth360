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

Ветка prep/health-2.0-license-notices включает полный MIT-текст Checker Qual и атрибуцию подтверждённых Apache-компонентов в офлайн-интерфейс. До релиза проверить фактический состав и NOTICE; не считать аудит завершённым.

## Фактические артефакты releaseRuntimeClasspath

Actions 48425640943, артефакт 16344702999, SHA-256 ZIP 0225298d51bdf8df3ba97c5614278d8c99ec4758f537103222b73ed3e57d58d5. Локально проверены manifest.json, 102 записи (101 уникальная координата), POM для всех 102, 22 встроенных юридических файла: 20 одинаковых Apache 2.0, один MIT Checker Qual и один BSD-style Health Connect external protobuf. Последний имеет SHA-256 a01b712fbb30f80b86851468b6fa58e80eab68f69f325e88bbc7ddf47cf1b063; исходный текст перенесён в офлайн-перечень. Отдельная строка copyright в исходном файле отсутствует; требуется проверка исходников. JSR305 POM указывает Apache 2.0, но дополнительные BSD-уведомления пока не исключены. POM Okio, J2ObjC и JetBrains annotations подтверждают Apache 2.0. Guava POM не содержит явной лицензии (наследование); исходный тег v31.1 проверен отдельно. Аудит не завершён: отсутствие встроенного файла лицензии не означает отсутствия обязательств. Повторить для итогового APK с возможной моделью.

### DataStore preferences external protobuf 1.1.3

В архиве 16344702999: JAR SHA-256 fcb3f373cf743426c85ebb0d3cc644aefaf26f39b7fa55bb90238d41b689eca7; POM SHA-256 0cc951e64389d0c7910c26b7d978307aa3c88cc0cbb63e6bdddf29b8d1fa31e1, BSD-3-Clause. По официальным release notes AndroidX версия 1.1.3 соответствует конечной ревизии ae63f655454c1548483e3f34d8f47d98ae21119b. В этой ревизии build.gradle (blob 506da7685d5c144163deb3944dd2e9dc1031b2bc) переупаковывает libs.protobufLite, а gradle/libs.versions.toml задаёт com.google.protobuf:protobuf-javalite:4.28.2. Исходная лицензия Protobuf v28.2 (blob 19b305b00060a774a9180fb916c14b49edb2008f) с copyright Google сохранена в APK. Это не доказательство точной версии Protobuf Health Connect, для которой остаётся отдельная проверка.
Источники: https://developer.android.com/jetpack/androidx/releases/datastore#1.1.3 ; https://github.com/androidx/androidx/blob/ae63f655454c1548483e3f34d8f47d98ae21119b/gradle/libs.versions.toml ; https://github.com/protocolbuffers/protobuf/blob/v28.2/LICENSE


### JSR305 3.0.2 — проверены бинарный JAR и исходники

Actions 48429029376, artifact 16347580495; SHA-256 ZIP b0d020ec189da35129ed9db65fcbcee1cbe747227b50878d82f634b347c5b7d0. JAR 766ad2a0783f2687962c8ad74ceecc38a28b9f72a2d085ee438b7813e928d0c7; sources JAR 1c9e85e272d0708c6a591dc74828c71603053b48cc75ae83cce56912a2aa063b. POM и MANIFEST.MF бинарного JAR указывают Apache 2.0; отдельных LICENSE/NOTICE в обоих JAR нет. Upstream FindBugs LICENSE-jsr305.txt указывает New BSD для reference implementation, но не содержит строки copyright и не привязан к этой Maven-версии. Четыре исходных файла javax/annotation/concurrent/{GuardedBy,Immutable,NotThreadSafe,ThreadSafe}.java имеют одинаковое уведомление: Copyright (c) 2005 Brian Goetz; Creative Commons Attribution License 2.5; http://www.jcip.net. Нельзя считать один Apache 2.0 исчерпывающей атрибуцией. Добавить сохранённое уведомление автора и ссылку на CC BY 2.5, отдельно установить точный BSD copyright по исходному проекту и проверить наличие этих классов в итоговом APK. Не утверждать, что правовое расхождение закрыто.
Источники: https://repo.maven.apache.org/maven2/com/google/code/findbugs/jsr305/3.0.2/ ; https://github.com/findbugsproject/findbugs/blob/master/findbugs/licenses/LICENSE-jsr305.txt ; https://creativecommons.org/licenses/by/2.5/ .

Уведомление JCIP внесено в офлайн-перечень компонентов в отдельной ветке. Проверены SHA-256 исходных архивов; это не закрывает вопрос BSD и состава финального APK.

## Дополнительное подтверждение лицензии нативной модели и Health Connect

- llama.cpp: исходный LICENSE на закреплённой ревизии ec428b02c347767f24c78111309e3f30d2ada289 (Git blob acb96ce78e0486e9dc7602cdcdd2f491c34f335a) совпадает с содержимым app/src/main/assets/licenses/llama.cpp.txt (Git blob acb96ce78e0486e9dc7602cdcdd2f491c34f335a). Источник: https://github.com/ggml-org/llama.cpp/blob/ec428b02c347767f24c78111309e3f30d2ada289/LICENSE . Private signing #11 проверил наличие текста в APK; полный аудит встроенных нативных компонентов ещё требуется.
- Официальные AndroidX release notes подтверждают использование protobuf 4.28.2 начиная с Health Connect 1.1.0-alpha10; stable 1.1.0 выпущен 08.10.2025 без изменений относительно предыдущего RC. Диапазон rc03 заканчивается на 498142189ccc4299e3f4ad2b998a27686431272d. Источник: https://developer.android.com/jetpack/androidx/releases/health-connect . Доступ к точному build-файлу этой ревизии не получен; не утверждать окончательную версию переупакованного protobuf только по более раннему changelog. Требуется подтвердить точную исходную версию и copyright перед закрытием аудита.

### Health Connect — подтверждение исходной зависимости

Actions 48497466891, job 148983205628, artifact 16377352120: получены build.gradle и libs.versions.toml из AndroidX revision 498142189ccc4299e3f4ad2b998a27686431272d через android.googlesource.com. Build metadata: repackage(libs.protobufLite); protobufLite = com.google.protobuf:protobuf-javalite; protobuf = 4.28.2. Исходный LICENSE Protobuf v28.2 (blob 19b305b00060a774a9180fb916c14b49edb2008f) точно совпадает с уже включённым DataStore-Protobuf.txt. В Components.txt добавлено уведомление Copyright 2008 Google Inc. и ссылка на общий текст; исходный Health-Connect-Protobuf.txt сохранён. Требуется повторная проверка включения уведомлений в итоговый APK; это не завершает общий лицензионный аудит.

### JSR305 — исходное уведомление BSD

Actions 48511467695, job 149030533103: оригинальный текст ri/LICENSE получен из chromium.googlesource.com/external/jsr-305, ревизия fdfdc61084f5084c0ea2fd344c3840c4bda3e893. Copyright (c) 2007-2009, JSR305 expert group. SHA-256 исходного файла fb9bdee1ef51ee85a17d04fda7fbf0ea2af92454b151a252c13cea7a720f3a8b. Текст добавлен в assets/licenses/JSR305-BSD.txt и офлайн-перечень; сохранены ранее найденные Apache 2.0 и JCIP CC BY 2.5. Это дополнительная атрибуция исходной реализации, не подтверждение идентичности Maven JAR исходникам или полного правового аудита.

## Актуальный технический срез 2.1.0 — 23.12.2026

Исторические сведения о 2.0 выше не являются требованиями или инвентарём текущего выпуска. Фиксированный предел 200 МБ отменён; отдельный Qwen/llama runtime удалён, локальный OCR сохранён. Источник актуального среза: commit 60917de7df17e3b1f830160c178978f9283bbce2, все четыре CI успешны. Независимо скачаны и проверены CRC ZIP: license-review-evidence 17643212067 (run 51285840681), SHA-256 c71a2e25a57a4e61d3da4feaa0737d0e904c29c1185615229b3621bd0987d85a; signed-verification-evidence-only 17642924505 (run 51285840796), SHA-256 c97515f35cb787c4620e934ab944d16d47eb0773cd977bcc109c057a9e2c3bb5.

Подписанный APK: 37 662 694 байта; SHA-256 по свидетельству CI 45a4760ddf3fff55bcd3c1977d2d258bac0780875c3ef332e729fc32aa5c1779. Файлы baseline-signature.txt и candidate-signature.txt побайтно совпадают. Это сверка evidence, не независимая проверка подписи самого APK в этом срезе.

releaseRuntimeClasspath содержит 141 уникальную координату group:artifact, включая ограничения и варианты. Все 15 координат вне AndroidX/Kotlin/coroutines перечислены в Components.txt (Gson указан без версии): Gson 2.12.1, JSR305 3.0.2, error_prone_annotations 2.36.0, Guava 31.1-android, failureaccess 1.0.1, listenablefuture 9999.0-empty-to-avoid-conflict-with-guava, j2objc-annotations 1.3, ZXing Core 3.5.4, Okio и Okio JVM 3.4.0, Tesseract4Android 4.9.0, SQLCipher Android 4.21.0, checker-qual 3.12.0, JetBrains annotations 23.0.0, JSpecify 1.0.0.

Подписанный APK по apk-entries.txt содержит все 14 файлов assets/licenses/ из текущего офлайн-перечня и три встроенных LICENSE.txt (AndroidX annotation, Health Connect external protobuf, Health Connect proto). Native inventory: arm64-v8a и x86_64, по семь .so на ABI (androidx.graphics.path, datastore_shared_counter, jpeg, leptonica, pngx, sqlcipher, tesseract), выравнивание 16 КиБ подтверждено CI. Устаревший языковой runtime/weights отсутствуют по signed inventory. Состав соответствует актуальному перечню в рамках проверенных метаданных.

**Ограничения:** наличие файлов не доказывает полноту NOTICE или соблюдение всех юридических обязательств. Остаётся сверка точных LICENSE/NOTICE фактически разрешённых AAR/JAR и включённых транзитивных компонентов, прав на название/иконку, итогового подписанного APK после последних изменений и актуальных деклараций RuStore. Не закрывать #10 на основании одного инвентаря. Новый commit bb5187fe6820e07bdfe9f965a4f63f841ac5969c меняет визуальные компоненты, проверка ещё выполняется.
