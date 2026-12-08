from pathlib import Path

root = Path(__file__).resolve().parents[2] / "Health360"
main_path = root / "app/src/main/java/ru/health360/app/MainActivity.kt"
main = main_path.read_text(encoding="utf-8")

old_nav = '''    Scaffold(containerColor = Bg, bottomBar = {
        NavigationBar(containerColor = Panel) {
            val labels = listOf("Главная", "Дневник", "Препараты", "Напоминания", "Аналитика", "Архив", "Анализы", "ИИ")
            val icons = listOf(Icons.Default.Home, Icons.Default.Favorite, Icons.Default.Medication, Icons.Default.Notifications, Icons.Default.Insights, Icons.Default.FolderOpen, Icons.Default.Description, Icons.Default.AutoAwesome)
            labels.forEachIndexed { i, label -> NavigationBarItem(selected = tab == i, onClick = { tab = i }, icon = { Icon(icons[i], null) }, label = { Text(label, fontSize = 10.sp, fontWeight = if (tab == i) FontWeight.SemiBold else FontWeight.Normal) }) }
        }
    }) { padding ->'''
new_nav = '''    var moreMenuExpanded by remember { mutableStateOf(false) }
    Scaffold(containerColor = Bg, bottomBar = {
        Box {
            NavigationBar(containerColor = Panel) {
                NavigationBarItem(
                    selected = tab == 0,
                    onClick = { tab = 0; moreMenuExpanded = false },
                    icon = { Icon(Icons.Default.Home, contentDescription = "Главная") },
                    label = { Text("Главная", maxLines = 1, softWrap = false, fontSize = 10.sp) }
                )
                NavigationBarItem(
                    selected = tab == 1,
                    onClick = { tab = 1; moreMenuExpanded = false },
                    icon = { Icon(Icons.Default.Favorite, contentDescription = "Дневник") },
                    label = { Text("Дневник", maxLines = 1, softWrap = false, fontSize = 10.sp) }
                )
                NavigationBarItem(
                    selected = tab == 2,
                    onClick = { tab = 2; moreMenuExpanded = false },
                    icon = { Icon(Icons.Default.Medication, contentDescription = "Лекарства") },
                    label = { Text("Лекарства", maxLines = 1, softWrap = false, fontSize = 10.sp) }
                )
                NavigationBarItem(
                    selected = tab >= 3,
                    onClick = { moreMenuExpanded = true },
                    icon = { Icon(Icons.Default.MoreHoriz, contentDescription = "Ещё") },
                    label = { Text("Ещё", maxLines = 1, softWrap = false, fontSize = 10.sp) }
                )
            }
            DropdownMenu(expanded = moreMenuExpanded, onDismissRequest = { moreMenuExpanded = false }) {
                val moreItems = listOf(
                    Triple("Напоминания", Icons.Default.Notifications, 3),
                    Triple("Аналитика", Icons.Default.Insights, 4),
                    Triple("Архив", Icons.Default.FolderOpen, 5),
                    Triple("Анализы", Icons.Default.Description, 6),
                    Triple("ИИ-помощник", Icons.Default.AutoAwesome, 7),
                    Triple("О приложении", Icons.Default.Info, 8)
                )
                moreItems.forEach { (label, icon, destination) ->
                    DropdownMenuItem(
                        text = { Text(label) },
                        leadingIcon = { Icon(icon, contentDescription = null) },
                        onClick = { tab = destination; moreMenuExpanded = false }
                    )
                }
            }
        }
    }) { padding ->'''
if old_nav not in main:
    raise SystemExit("Bottom navigation source block not found")
main = main.replace(old_nav, new_nav, 1)

old_switch = '''                else -> LocalHealthAssistantScreen(measurements, medicines, reminders, intakes)
            }'''
new_switch = '''                7 -> LocalHealthAssistantScreen(measurements, medicines, reminders, intakes)
                else -> AboutAppScreen(version = packageInfo.versionName ?: "—")
            }'''
if old_switch not in main:
    raise SystemExit("Tab routing block not found")
main = main.replace(old_switch, new_switch, 1)

about_screen = r"""

@Composable private fun AboutAppScreen(version: String) {
    val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var updateRelease by remember { mutableStateOf<AppRelease?>(null) }
    var updateStatus by remember { mutableStateOf("Проверяем наличие обновлений…") }
    var checkingUpdate by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        checkingUpdate = true
        try {
            updateRelease = AppUpdateManager.check(context)
            updateStatus = if (updateRelease == null) "Установлена последняя доступная версия" else "Доступна версия ${updateRelease!!.versionName}"
        } catch (e: Exception) {
            updateStatus = "Проверка не удалась. Проверьте подключение к интернету."
        } finally {
            checkingUpdate = false
        }
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp)
    ) {
        item {
            ScreenTitle("О приложении", "Сведения о разработчике, назначении и правилах использования")
            Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text("МОЁ ЗДОРОВЬЕ", color = Mint, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text("Версия $version", color = Muted, fontSize = 12.sp)
                    Text("Разработчик", color = Muted, fontSize = 12.sp)
                    Text("Антон Ильинов", fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                    Text("Связь с разработчиком", color = Muted, fontSize = 12.sp)
                    TextButton(onClick = { uriHandler.openUri("mailto:antonili882@gmail.com?subject=Моё%20здоровье") }) {
                        Icon(Icons.Default.Email, null)
                        Spacer(Modifier.width(8.dp))
                        Text("antonili882@gmail.com")
                    }
                }
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Обновления", color = Mint, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Text(updateStatus, color = Color.White, fontSize = 12.sp)
                    if (updateRelease != null) {
                        Text("Новая версия: ${updateRelease!!.versionName}", color = Mint, fontWeight = FontWeight.Medium, fontSize = 13.sp)
                        Text("Обновление устанавливается поверх текущей версии. При сохранении подписи приложения Android оставляет дневник, лекарства и настройки на месте.", color = Muted, fontSize = 11.sp)
                        Button(onClick = {
                            val release = updateRelease ?: return@Button
                            scope.launch {
                                updateStatus = "Загружаем и проверяем APK…"
                                runCatching { AppUpdateManager.downloadAndInstall(context, release) }
                                    .onFailure { updateStatus = it.message ?: "Не удалось установить обновление" }
                            }
                        }, modifier = Modifier.fillMaxWidth()) { Text("Скачать и установить") }
                    }
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                checkingUpdate = true
                                updateStatus = "Проверяем…"
                                try {
                                    updateRelease = AppUpdateManager.check(context)
                                    updateStatus = if (updateRelease == null) "Установлена последняя доступная версия" else "Доступна версия ${updateRelease!!.versionName}"
                                } catch (e: Exception) {
                                    updateStatus = "Не удалось проверить обновления: ${e.message ?: "ошибка сети"}"
                                } finally { checkingUpdate = false }
                            }
                        },
                        enabled = !checkingUpdate,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(if (checkingUpdate) "Проверка…" else "Проверить обновления") }
                }
            }
        }
        item {
            AboutInfoCard("Назначение приложения",
                "«Моё здоровье» — персональный электронный журнал для самостоятельной записи и просмотра показателей здоровья, сведений о препаратах, напоминаний, документов и результатов анализов. Приложение предоставляет справочные инструменты и не оказывает медицинские услуги.")
        }
        item {
            AboutInfoCard("Важное медицинское предупреждение",
                "Приложение не является медицинским изделием, медицинской организацией или заменой консультации врача. Оно не предназначено для диагностики, лечения, профилактики заболеваний или принятия решений о назначении, отмене и изменении дозировок лекарств. Графики, средние значения, распознавание текста и ответы встроенного помощника могут содержать ошибки и не должны использоваться как единственное основание для медицинских решений. При ухудшении самочувствия обратитесь за медицинской помощью; при неотложном состоянии вызовите экстренную службу.")
        }
        item {
            AboutInfoCard("Данные и конфиденциальность",
                "Записи дневника, список препаратов, напоминания и журнал приёма сохраняются в локальной базе данных приложения на устройстве. Приложение не предоставляет разработчику доступ к этим записям через личный кабинет. По выбору пользователя файлы резервных копий и отчёты могут сохраняться или передаваться через другие приложения и сервисы — их обработка регулируется правилами соответствующих сервисов. Для распознавания анализов приложение может загружать языковые файлы OCR с GitHub; сами фотографии и результаты анализов для этой загрузки не отправляются. При подключении Health Connect чтение отдельных показателей возможно только после выдачи пользователем соответствующих разрешений.")
        }
        item {
            AboutInfoCard("Ответственность и ограничения",
                "Пользователь самостоятельно проверяет правильность введённых данных, распознанного текста, расчётов и экспортированных отчётов. Разработчик не гарантирует абсолютную точность, полноту, бесперебойную работу или пригодность приложения для конкретной медицинской задачи. В пределах, допускаемых применимым законодательством, разработчик не отвечает за решения, принятые исключительно на основании информации приложения, ошибки исходных данных, потерю данных вследствие действий пользователя, неисправности устройства или сторонних сервисов. Этот раздел не ограничивает права потребителя и не исключает ответственность, которую нельзя ограничить по закону.")
        }
        item {
            AboutInfoCard("Резервные копии и удаление данных",
                "Рекомендуется регулярно создавать резервную копию и хранить её в безопасном месте. Удаление приложения или очистка его данных может привести к удалению локальных записей. Экспортированные копии, документы и файлы, сохранённые в других приложениях или облачных хранилищах, необходимо удалять отдельно.")
        }
        item {
            AboutInfoCard("Разрешения",
                "Уведомления используются для напоминаний. Доступ к Health Connect запрашивается отдельно и только для выбранных показателей. Доступ к выбранным пользователем PDF-файлам и изображениям нужен для медицинского архива и распознавания анализов.")
        }
        item {
            Text("Используя приложение, вы подтверждаете, что ознакомились с его назначением и ограничениями. Политика конфиденциальности и условия использования доступны также в публичном репозитории проекта.",
                color = Muted, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 4.dp))
            OutlinedButton(onClick = { uriHandler.openUri("https://github.com/ant16300/myhealth360/blob/main/PRIVACY.md") }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Policy, null)
                Spacer(Modifier.width(8.dp))
                Text("Политика конфиденциальности")
            }
            OutlinedButton(onClick = { uriHandler.openUri("https://github.com/ant16300/myhealth360/blob/main/TERMS.md") }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Description, null)
                Spacer(Modifier.width(8.dp))
                Text("Условия использования")
            }
            Text("© Антон Ильинов", color = Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

@Composable private fun AboutInfoCard(title: String, body: String) {
    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, color = Mint, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            Text(body, color = Color.White, fontSize = 12.sp, lineHeight = 17.sp)
        }
    }
}
"""
if "private fun AboutAppScreen" not in main:
    main += about_screen
main_path.write_text(main, encoding="utf-8")

gradle_path = root / "app/build.gradle.kts"
gradle = gradle_path.read_text(encoding="utf-8")
gradle = gradle.replace('versionCode = 8', 'versionCode = 9').replace('versionName = "1.6.0"', 'versionName = "1.6.1"')
gradle_path.write_text(gradle, encoding="utf-8")

readme_path = root / "README.md"
readme = readme_path.read_text(encoding="utf-8")
if "## Обновление 1.6.1" not in readme:
    readme += "\n\n## Обновление 1.6.1\n- Добавлен раздел «О приложении» с информацией о разработчике, контактами, медицинскими предупреждениями и сведениями о данных.\n- Нижняя навигация упрощена: три основных раздела и меню «Ещё».\n"
readme_path.write_text(readme, encoding="utf-8")

if "AboutAppScreen" not in main or 'versionName = "1.6.1"' not in gradle:
    raise SystemExit("1.6.1 source validation failed")
if "antonili882@gmail.com" not in main or "PRIVACY.md" not in main:
    raise SystemExit("About screen content validation failed")
print("Health360 1.6.1 About screen and compact navigation validated")
