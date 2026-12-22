#!/usr/bin/env pwsh
#requires -Version 7.0
<#
.SYNOPSIS
    Seeds realistic demo sellers, customers and products through the BFF admin API.

.DESCRIPTION
    Idempotent: entities are matched by seller/customer email and product SKU and skipped
    if they already exist. Seeds 80 sellers, 200 customers and 340 products (10x the
    original demo dataset) with varied names, categories, prices and stock levels.
    Every created account uses password "qwerty".
    Requires a running stack (make up) and BFF available at -BaseUrl.

.EXAMPLE
    pwsh ./scripts/seed-demo-data.ps1
    pwsh ./scripts/seed-demo-data.ps1 -BaseUrl http://localhost:8087 -AdminToken local-admin-token
#>
param(
    [string]$BaseUrl = "http://localhost:8087",
    [string]$AdminToken = $(if ($env:BFF_ADMIN_TOKEN) { $env:BFF_ADMIN_TOKEN } else { "local-admin-token" })
)

Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8
$OutputEncoding = [System.Text.Encoding]::UTF8
$script:AdminSession = New-Object Microsoft.PowerShell.Commands.WebRequestSession
$script:BaseUrl = $BaseUrl.TrimEnd('/')
$script:Password = "qwerty"

function Get-ResponseText($response) {
    if ($null -eq $response.Content) {
        return ""
    }
    if ($response.Content -is [byte[]]) {
        return [System.Text.Encoding]::UTF8.GetString($response.Content)
    }
    return [string]$response.Content
}

function Invoke-Bff {
    param(
        [Parameter(Mandatory)][string]$Method,
        [Parameter(Mandatory)][string]$Path,
        [AllowNull()]$Body = $null
    )
    $params = @{
        Method          = $Method
        Uri             = "$script:BaseUrl$Path"
        WebSession      = $script:AdminSession
        SkipHttpErrorCheck = $true
    }
    if ($null -ne $Body) {
        $params.ContentType = "application/json; charset=utf-8"
        $params.Body = ($Body | ConvertTo-Json -Compress -Depth 10)
    }
    $response = Invoke-WebRequest @params
    $text = Get-ResponseText $response
    if ($response.StatusCode -lt 200 -or $response.StatusCode -ge 300) {
        throw "$Method $Path failed: HTTP $($response.StatusCode) $text"
    }
    if ([string]::IsNullOrWhiteSpace($text)) {
        return $null
    }
    return ($text | ConvertFrom-Json -Depth 20)
}

function Get-AllItems {
    param([Parameter(Mandatory)][string]$Path)
    $items = [System.Collections.Generic.List[object]]::new()
    $page = 0
    while ($true) {
        $separator = if ($Path.Contains("?")) { "&" } else { "?" }
        $payload = Invoke-Bff -Method GET -Path "$Path${separator}page=$page&size=100"
        if ($null -ne $payload.items) {
            foreach ($item in @($payload.items)) {
                $items.Add($item)
            }
        }
        $page++
        if ($page -ge [int]$payload.totalPages) {
            break
        }
    }
    return $items.ToArray()
}

$sellers = @(
    @{ name = "Северный Обжиг"; email = "hello@nordic-roast.example.com" }
    @{ name = "Чайная мастерская «Лист»"; email = "shop@list-tea.example.com" }
    @{ name = "Керамика и Дом"; email = "studio@keramika-home.example.com" }
    @{ name = "Лавка Повара"; email = "orders@lavka-povara.example.com" }
    @{ name = "Бумага и Тушь"; email = "hello@bumaga-tush.example.com" }
    @{ name = "Green Trail"; email = "team@green-trail.example.com" }
    @{ name = "Техно Уголок"; email = "support@techno-ugol.example.com" }
    @{ name = "Сад на Подоконнике"; email = "care@sad-podokonnik.example.com" }
)

$customers = @(
    @{ name = "Анна Смирнова"; email = "anna.smirnova@example.com" }
    @{ name = "Дмитрий Волков"; email = "dmitry.volkov@example.com" }
    @{ name = "Елена Морозова"; email = "elena.morozova@example.com" }
    @{ name = "Иван Петров"; email = "ivan.petrov@example.com" }
    @{ name = "Мария Кузнецова"; email = "maria.kuznetsova@example.com" }
    @{ name = "Сергей Соколов"; email = "sergey.sokolov@example.com" }
    @{ name = "Ольга Попова"; email = "olga.popova@example.com" }
    @{ name = "Алексей Лебедев"; email = "alexey.lebedev@example.com" }
    @{ name = "Татьяна Новикова"; email = "tatiana.novikova@example.com" }
    @{ name = "Михаил Орлов"; email = "mikhail.orlov@example.com" }
    @{ name = "Ксения Фёдорова"; email = "ksenia.fedorova@example.com" }
    @{ name = "Артём Белов"; email = "artem.belov@example.com" }
    @{ name = "Наталья Гусева"; email = "natalia.guseva@example.com" }
    @{ name = "Павел Комаров"; email = "pavel.komarov@example.com" }
    @{ name = "Виктория Зайцева"; email = "victoria.zaytseva@example.com" }
    @{ name = "Роман Тимофеев"; email = "roman.timofeev@example.com" }
    @{ name = "Юлия Киселёва"; email = "yulia.kiseleva@example.com" }
    @{ name = "Андрей Макаров"; email = "andrey.makarov@example.com" }
    @{ name = "София Никитина"; email = "sofia.nikitina@example.com" }
    @{ name = "Максим Егоров"; email = "maksim.egorov@example.com" }
)

$products = @(
    @{ sku = "COFFEE-ETHIOPIA-250"; sellerEmail = "hello@nordic-roast.example.com"; name = "Эфиопия Иргачеффе, 250 г"; description = "Светлая обжарка. Ноты жасмина, бергамота и белого персика."; unitPrice = 14.90; initialQuantity = 80; lowStockThreshold = 15 }
    @{ sku = "COFFEE-KENYA-AA-250"; sellerEmail = "hello@nordic-roast.example.com"; name = "Кения AA, 250 г"; description = "Яркая кислотность, ноты чёрной смородины и грейпфрута."; unitPrice = 16.50; initialQuantity = 60; lowStockThreshold = 12 }
    @{ sku = "COFFEE-BRAZIL-500"; sellerEmail = "hello@nordic-roast.example.com"; name = "Бразилия Серрадо, 500 г"; description = "Средняя обжарка. Молочный шоколад, орех и карамель."; unitPrice = 19.90; initialQuantity = 45; lowStockThreshold = 10 }
    @{ sku = "COFFEE-DECAFF-250"; sellerEmail = "hello@nordic-roast.example.com"; name = "Колумбия декаф, 250 г"; description = "Бескофеиновая арабика с нотами какао и сухофруктов."; unitPrice = 15.90; initialQuantity = 7; lowStockThreshold = 10 }
    @{ sku = "COFFEE-POUR-OVER-SET"; sellerEmail = "hello@nordic-roast.example.com"; name = "Набор для пуровера"; description = "Керамическая воронка, 100 фильтров и мерная ложка."; unitPrice = 24.50; initialQuantity = 25; lowStockThreshold = 5 }

    @{ sku = "TEA-SENCHA-100"; sellerEmail = "shop@list-tea.example.com"; name = "Сенча, 100 г"; description = "Японский зелёный чай с травянистыми и морскими нотами."; unitPrice = 11.50; initialQuantity = 70; lowStockThreshold = 15 }
    @{ sku = "TEA-ASSAM-150"; sellerEmail = "shop@list-tea.example.com"; name = "Ассам, 150 г"; description = "Плотный чёрный чай с солодовыми нотами, хорошо сочетается с молоком."; unitPrice = 9.90; initialQuantity = 55; lowStockThreshold = 10 }
    @{ sku = "TEA-EARL-GREY-100"; sellerEmail = "shop@list-tea.example.com"; name = "Эрл Грей, 100 г"; description = "Классический чёрный чай с бергамотом и цитрусовой цедрой."; unitPrice = 10.50; initialQuantity = 40; lowStockThreshold = 10 }
    @{ sku = "TEA-MATCHA-50"; sellerEmail = "shop@list-tea.example.com"; name = "Матча церемониальная, 50 г"; description = "Церемониальный сорт матчи: сливочный вкус и яркий зелёный цвет."; unitPrice = 18.90; initialQuantity = 30; lowStockThreshold = 6 }
    @{ sku = "TEA-HERBAL-SET"; sellerEmail = "shop@list-tea.example.com"; name = "Набор травяных чаёв, 5 видов"; description = "Мята, ромашка, липа, иван-чай и чабрец в отдельной упаковке."; unitPrice = 21.00; initialQuantity = 18; lowStockThreshold = 5 }

    @{ sku = "CERAMIC-MUG-CLAY"; sellerEmail = "studio@keramika-home.example.com"; name = "Кружка ручной работы «Глина»"; description = "Глазурованная керамика, объём 350 мл. Подходит для кофе и чая."; unitPrice = 13.50; initialQuantity = 50; lowStockThreshold = 10 }
    @{ sku = "CERAMIC-TEAPOT-800"; sellerEmail = "studio@keramika-home.example.com"; name = "Чайник керамический, 0,8 л"; description = "Ручная работа, внутренняя эмаль и съёмное ситечко из нержавеющей стали."; unitPrice = 29.90; initialQuantity = 22; lowStockThreshold = 5 }
    @{ sku = "CERAMIC-PLATES-4"; sellerEmail = "studio@keramika-home.example.com"; name = "Набор тарелок, 4 шт."; description = "Тарелки диаметром 23 см для повседневной сервировки. Можно мыть в посудомойке."; unitPrice = 34.00; initialQuantity = 16; lowStockThreshold = 4 }
    @{ sku = "CERAMIC-VASE-AMBER"; sellerEmail = "studio@keramika-home.example.com"; name = "Ваза для сухоцветов «Янтарь»"; description = "Матовая керамика медового оттенка, высота 18 см."; unitPrice = 17.50; initialQuantity = 28; lowStockThreshold = 5 }

    @{ sku = "KITCHEN-CAST-IRON-26"; sellerEmail = "orders@lavka-povara.example.com"; name = "Чугунная сковорода, 26 см"; description = "Толстые стенки и ровный прогрев для стейков и домашних ужинов."; unitPrice = 44.90; initialQuantity = 20; lowStockThreshold = 5 }
    @{ sku = "KITCHEN-CHEF-KNIFE-20"; sellerEmail = "orders@lavka-povara.example.com"; name = "Нож шеф-повара, 20 см"; description = "Кованая нержавеющая сталь и эргономичная рукоять из бука."; unitPrice = 32.50; initialQuantity = 24; lowStockThreshold = 6 }
    @{ sku = "KITCHEN-OAK-BOARD"; sellerEmail = "orders@lavka-povara.example.com"; name = "Разделочная доска из дуба"; description = "Массив дуба, размер 38×25 см, обработана льняным маслом."; unitPrice = 23.00; initialQuantity = 40; lowStockThreshold = 8 }
    @{ sku = "KITCHEN-THERMOMETER"; sellerEmail = "orders@lavka-povara.example.com"; name = "Термометр для мяса"; description = "Механический термометр с диапазоном от 0 до 120 °C."; unitPrice = 12.90; initialQuantity = 35; lowStockThreshold = 8 }

    @{ sku = "PAPER-NOTEBOOK-A5"; sellerEmail = "hello@bumaga-tush.example.com"; name = "Блокнот в точку, А5"; description = "96 страниц плотной бумаги, твёрдая обложка, закладка-лента."; unitPrice = 7.90; initialQuantity = 90; lowStockThreshold = 20 }
    @{ sku = "PAPER-GEL-PENS-6"; sellerEmail = "hello@bumaga-tush.example.com"; name = "Набор гелевых ручек, 6 шт."; description = "Цвета: чёрный, синий, красный, зелёный, фиолетовый и бирюзовый."; unitPrice = 6.50; initialQuantity = 75; lowStockThreshold = 15 }
    @{ sku = "PAPER-PLANNER-2027"; sellerEmail = "hello@bumaga-tush.example.com"; name = "Ежедневник на 2027 год"; description = "Недатированный блок с разворотами по неделям и наклейками."; unitPrice = 14.50; initialQuantity = 45; lowStockThreshold = 10 }
    @{ sku = "PAPER-KRAFT-ENVELOPES"; sellerEmail = "hello@bumaga-tush.example.com"; name = "Крафт-конверты, 20 шт."; description = "Плотный крафт без кислоты, клеевой клапан, формат C5."; unitPrice = 5.90; initialQuantity = 110; lowStockThreshold = 20 }

    @{ sku = "TRAIL-THERMO-MUG-450"; sellerEmail = "team@green-trail.example.com"; name = "Термокружка, 450 мл"; description = "Двойная стенка из нержавеющей стали, герметичная крышка."; unitPrice = 18.90; initialQuantity = 48; lowStockThreshold = 10 }
    @{ sku = "TRAIL-BACKPACK-18"; sellerEmail = "team@green-trail.example.com"; name = "Городской рюкзак, 18 л"; description = "Переработанный полиэстер, отделение для ноутбука 14 дюймов, дождевик в комплекте."; unitPrice = 42.00; initialQuantity = 17; lowStockThreshold = 4 }
    @{ sku = "TRAIL-BOTTLE-750"; sellerEmail = "team@green-trail.example.com"; name = "Многоразовая бутылка, 750 мл"; description = "Бутылка из переработанной стали с широким горлышком."; unitPrice = 14.90; initialQuantity = 65; lowStockThreshold = 12 }
    @{ sku = "TRAIL-FRUIT-BAGS"; sellerEmail = "team@green-trail.example.com"; name = "Набор эко-мешочков для фруктов"; description = "Три многоразовых мешочка из органического хлопка разных размеров."; unitPrice = 8.90; initialQuantity = 80; lowStockThreshold = 15 }

    @{ sku = "TECH-USB-C-CABLE-2M"; sellerEmail = "support@techno-ugol.example.com"; name = "Кабель USB-C, 2 м"; description = "Нейлоновая оплётка и поддержка зарядки до 60 Вт."; unitPrice = 9.90; initialQuantity = 100; lowStockThreshold = 20 }
    @{ sku = "TECH-WIRELESS-CHARGER"; sellerEmail = "support@techno-ugol.example.com"; name = "Беспроводная зарядка, 15 Вт"; description = "Компактная площадка с индикатором и защитой от перегрева."; unitPrice = 24.90; initialQuantity = 38; lowStockThreshold = 8 }
    @{ sku = "TECH-LAPTOP-STAND"; sellerEmail = "support@techno-ugol.example.com"; name = "Подставка для ноутбука"; description = "Алюминиевая подставка с регулируемым наклоном для экранов 11–16 дюймов."; unitPrice = 27.50; initialQuantity = 26; lowStockThreshold = 6 }
    @{ sku = "TECH-LED-DESK-LAMP"; sellerEmail = "support@techno-ugol.example.com"; name = "Настольная LED-лампа"; description = "Три режима цветовой температуры и плавная регулировка яркости."; unitPrice = 31.90; initialQuantity = 19; lowStockThreshold = 5 }

    @{ sku = "GARDEN-SELF-WATER-POTS"; sellerEmail = "care@sad-podokonnik.example.com"; name = "Набор горшков с автополивом"; description = "Три горшка диаметром 14, 16 и 18 см с резервуаром для воды."; unitPrice = 16.90; initialQuantity = 42; lowStockThreshold = 8 }
    @{ sku = "GARDEN-SOIL-5L"; sellerEmail = "care@sad-podokonnik.example.com"; name = "Грунт универсальный, 5 л"; description = "Рыхлый торфяной грунт с перлитом для комнатных растений."; unitPrice = 6.90; initialQuantity = 55; lowStockThreshold = 10 }
    @{ sku = "GARDEN-SPRAYER-1L"; sellerEmail = "care@sad-podokonnik.example.com"; name = "Опрыскиватель, 1 л"; description = "Ручной помповый опрыскиватель с регулируемой форсункой."; unitPrice = 11.90; initialQuantity = 30; lowStockThreshold = 6 }
    @{ sku = "GARDEN-BASIL-SEEDS"; sellerEmail = "care@sad-podokonnik.example.com"; name = "Семена базилика"; description = "Сорт с крупными ароматными листьями, 50 семян."; unitPrice = 3.90; initialQuantity = 120; lowStockThreshold = 20 }
)

# ---- 10x demo dataset: 80 sellers, 200 customers, 340 products ----

$extraSellerGroups = @{
    "home-decor" = @(
        @{ name = "Дом и Уют"; email = "hello@dom-i-uyut.example.com" }
        @{ name = "Лавка домашних мелочей"; email = "shop@dom-melochi.example.com" }
        @{ name = "Интерьерная мастерская «Уют»"; email = "studio@uyut-interior.example.com" }
        @{ name = "Полка декора"; email = "orders@polka-dekora.example.com" }
    )
    "textiles" = @(
        @{ name = "Тёплый Текстиль"; email = "hello@teply-tekstil.example.com" }
        @{ name = "Льняная История"; email = "shop@ln-history.example.com" }
        @{ name = "Плед и Подушка"; email = "orders@pled-podushka.example.com" }
        @{ name = "Швейная Мануфактура"; email = "team@shveynaya-manufaktura.example.com" }
    )
    "cosmetics" = @(
        @{ name = "Травяная Аптека"; email = "hello@travyanaya-apteka.example.com" }
        @{ name = "Чистая Кожа"; email = "care@chistaya-kozha.example.com" }
        @{ name = "Ботаника и Масло"; email = "shop@botanika-maslo.example.com" }
        @{ name = "Минеральная Лаборатория"; email = "lab@mineral-lab.example.com" }
    )
    "jewelry" = @(
        @{ name = "Серебряная Мастерская"; email = "hello@serebryanaya-masterskaya.example.com" }
        @{ name = "Камень и Нить"; email = "shop@kamen-nit.example.com" }
        @{ name = "Ювелирный Уголок"; email = "orders@yuvelirny-ugolok.example.com" }
        @{ name = "Лавка Украшений «Аврора»"; email = "hello@avrora-jewelry.example.com" }
    )
    "books" = @(
        @{ name = "Книжный Подвал"; email = "hello@knizhny-podval.example.com" }
        @{ name = "Буквоедка"; email = "shop@bukvoedka.example.com" }
        @{ name = "Библиотека Путешественника"; email = "orders@biblioteka-puteshestviy.example.com" }
        @{ name = "Издательство Искра"; email = "team@iskra-press.example.com" }
    )
    "pets" = @(
        @{ name = "Хвост и Лапа"; email = "hello@hvost-lapa.example.com" }
        @{ name = "Зоолавка «Усы»"; email = "shop@usy-zooshop.example.com" }
        @{ name = "Пет-Маркет"; email = "orders@pet-market.example.com" }
        @{ name = "Друзья Питомцев"; email = "care@druzya-pitomcev.example.com" }
    )
    "toys" = @(
        @{ name = "Детская Мастерская"; email = "hello@detskaya-masterskaya.example.com" }
        @{ name = "Игрушки из Дерева"; email = "shop@wooden-toys.example.com" }
        @{ name = "Кубик и Кукла"; email = "orders@kubik-kukla.example.com" }
        @{ name = "Мир Настольных Игр"; email = "team@board-games-world.example.com" }
    )
    "sports" = @(
        @{ name = "Спорт и Воля"; email = "hello@sport-volya.example.com" }
        @{ name = "Фитнес-Лавка"; email = "shop@fitness-lavka.example.com" }
        @{ name = "Беговой Клуб"; email = "orders@run-club.example.com" }
        @{ name = "Вершина Спорта"; email = "team@vershina-sporta.example.com" }
    )
    "music" = @(
        @{ name = "Музыкальный Сундук"; email = "hello@music-sunduk.example.com" }
        @{ name = "Струна и Клавиша"; email = "shop@struna-klavisha.example.com" }
        @{ name = "Лавка Винила"; email = "orders@vinyl-lavka.example.com" }
        @{ name = "Звук и Форма"; email = "team@zvuk-forma.example.com" }
    )
    "lighting" = @(
        @{ name = "Тёплый Свет"; email = "hello@teply-svet.example.com" }
        @{ name = "Лампа и Люстра"; email = "shop@lampa-lyustra.example.com" }
        @{ name = "Световая Мастерская"; email = "orders@svet-masterskaya.example.com" }
        @{ name = "Уголок Света"; email = "team@ugolok-sveta.example.com" }
    )
    "bakery" = @(
        @{ name = "Пекарня «Утро»"; email = "hello@pekarnya-utro.example.com" }
        @{ name = "Сладкая Мастерская"; email = "shop@sladkaya-masterskaya.example.com" }
        @{ name = "Пряничный Дом"; email = "orders@pryanichny-dom.example.com" }
        @{ name = "Кондитерская «Ваниль»"; email = "team@vanil-confectionery.example.com" }
    )
    "pantry" = @(
        @{ name = "Бакалейная Лавка"; email = "hello@bakalejnaya-lavka.example.com" }
        @{ name = "Специи и Крупы"; email = "shop@spice-grain.example.com" }
        @{ name = "Медовый Ряд"; email = "orders@medovy-ryad.example.com" }
        @{ name = "Оливковая Ветвь"; email = "team@olive-branch.example.com" }
    )
    "flowers" = @(
        @{ name = "Цветочная Лавка «Пион»"; email = "hello@pion-flowers.example.com" }
        @{ name = "Флора и Стебель"; email = "shop@flora-stebel.example.com" }
        @{ name = "Букетная Мастерская"; email = "orders@buket-masterskaya.example.com" }
        @{ name = "Сад в Доме"; email = "team@sad-v-dome.example.com" }
    )
    "leather" = @(
        @{ name = "Кожевенная Мастерская"; email = "hello@kozhevnya.example.com" }
        @{ name = "Ремень и Сумка"; email = "shop@remen-sumka.example.com" }
        @{ name = "Мастерская «Стежок»"; email = "orders@stezhok-leather.example.com" }
        @{ name = "Кожа и Латунь"; email = "team@kozha-latun.example.com" }
    )
    "travel" = @(
        @{ name = "Дорога и Ветер"; email = "hello@doroga-veter.example.com" }
        @{ name = "Чемоданное Настроение"; email = "shop@chemodan-mood.example.com" }
        @{ name = "Туристическая Полка"; email = "orders@tourist-shelf.example.com" }
        @{ name = "Билет в Мир"; email = "team@bilet-v-mir.example.com" }
    )
    "art" = @(
        @{ name = "Кисть и Палитра"; email = "hello@kist-palitra.example.com" }
        @{ name = "Творческая Мастерская"; email = "shop@tvorcheskaya-masterskaya.example.com" }
        @{ name = "Магазин Художника"; email = "orders@artist-shop.example.com" }
        @{ name = "Графика и Краска"; email = "team@grafika-kraska.example.com" }
    )
    "gadgets" = @(
        @{ name = "Гаджет-Лавка"; email = "hello@gadget-lavka.example.com" }
        @{ name = "Провод и Порт"; email = "shop@provol-port.example.com" }
        @{ name = "Умный Дом"; email = "orders@smart-home.example.com" }
        @{ name = "Цифровой Уголок"; email = "team@digital-ugolok.example.com" }
    )
    "household" = @(
        @{ name = "Чистый Дом"; email = "hello@chisty-dom.example.com" }
        @{ name = "Лавка Хозяйки"; email = "shop@lavka-hozyayki.example.com" }
        @{ name = "Бытовая Помощь"; email = "orders@bytovaya-pomosch.example.com" }
        @{ name = "Уборка и Порядок"; email = "team@uborka-poryadok.example.com" }
    )
}

$generatedSellerCount = 0
foreach ($categoryKey in @($extraSellerGroups.Keys | Sort-Object)) {
    $categoryOrdinal = 0
    foreach ($sellerDef in $extraSellerGroups[$categoryKey]) {
        $generatedSellerCount++
        $sellers += @{
            name           = $sellerDef.name
            email          = $sellerDef.email
            category       = $categoryKey
            categoryOrdinal = $categoryOrdinal
            generatedIndex = $generatedSellerCount
        }
        $categoryOrdinal++
    }
}

$firstNames = @(
    "Александр|aleksandr", "Алексей|aleksey", "Алина|alina", "Анастасия|anastasia",
    "Андрей|andrey", "Анна|anna", "Антон|anton", "Валентина|valentina",
    "Валерия|valeriya", "Василий|vasiliy", "Виктор|viktor", "Виктория|victoria",
    "Владимир|vladimir", "Галина|galina", "Дарья|darya", "Денис|denis",
    "Егор|egor", "Екатерина|ekaterina", "Елена|elena", "Иван|ivan",
    "Игорь|igor", "Илья|ilya", "Ирина|irina", "Кирилл|kirill",
    "Ксения|ksenia", "Лариса|larisa", "Максим|maksim", "Маргарита|margarita",
    "Марина|marina", "Мария|maria", "Михаил|mihail", "Наталья|natalia",
    "Никита|nikita", "Олег|oleg", "Ольга|olga", "Павел|pavel",
    "Полина|polina", "Роман|roman", "Светлана|svetlana", "Сергей|sergey",
    "Снежана|snezhana", "София|sofia", "Станислав|stanislav", "Татьяна|tatiana",
    "Тимур|timur", "Юлия|yulia", "Ярослав|yaroslav"
) | ForEach-Object {
    $parts = $_.Split("|")
    @{ name = $parts[0]; latin = $parts[1] }
}

$lastNames = @(
    "Абрамова|abramova", "Александрова|aleksandrova", "Андреева|andreeva",
    "Артемьева|artemeva", "Белова|belova", "Богданова|bogdanova",
    "Васильева|vasileva", "Виноградова|vinogradova", "Воробьёва|vorobeva",
    "Григорьева|grigoreva", "Данилова|danilova", "Дмитриева|dmitrieva",
    "Егорова|egorova", "Ершова|ershova", "Жукова|zhukova",
    "Зайцева|zaytseva", "Захарова|zaharova", "Иванова|ivanova",
    "Ильина|ilina", "Казакова|kazakova", "Калинина|kalinina",
    "Карпова|karpova", "Киселёва|kiseleva", "Козлова|kozlova",
    "Комарова|komarova", "Королёва|koroleva", "Крылова|krylova",
    "Кузнецова|kuznetsova", "Куликова|kulikova", "Лебедева|lebedeva",
    "Макарова|makarova", "Максимова|maksimova", "Медведева|medvedeva",
    "Миронова|mironova", "Михайлова|mihaylova", "Морозова|morozova",
    "Назарова|nazarova", "Никитина|nikitina", "Новикова|novikova",
    "Орлова|orlova", "Осипова|osipova", "Павлова|pavlova",
    "Петрова|petrova", "Пономарёва|ponomareva", "Попова|popova",
    "Романова|romanova", "Семёнова|semenova", "Сергеева|sergeeva",
    "Сидорова|sidorova", "Смирнова|smirnova", "Соболева|soboleva",
    "Соколова|sokolova", "Соловьёва|soloveva", "Степанова|stepanova",
    "Тарасова|tarasova", "Тихонова|tihonova", "Титова|titova",
    "Фёдорова|fedorova", "Фомина|fomina", "Фролова|frolova",
    "Цветкова|cvetkova", "Чернова|chernova", "Шилова|shilova",
    "Щербакова|scherbakova", "Яковлева|yakovleva"
) | ForEach-Object {
    $parts = $_.Split("|")
    @{ name = $parts[0]; latin = $parts[1] }
}

$customerEmails = [System.Collections.Generic.HashSet[string]]::new([System.StringComparer]::OrdinalIgnoreCase)
foreach ($customer in $customers) {
    [void]$customerEmails.Add($customer.email)
}
$customerAttempt = 0
while ($customers.Count -lt 200) {
    $firstNameIndex = $customerAttempt % $firstNames.Count
    $first = $firstNames[$firstNameIndex]
    $cycle = [Math]::Floor($customerAttempt / $firstNames.Count)
    $lastIndex = [int]((($customerAttempt * 17) + ($cycle * 23)) % $lastNames.Count)
    $last = $lastNames[$lastIndex]
    $customerAttempt++
    $email = "$($first.latin).$($last.latin)@example.com"
    if (-not $customerEmails.Add($email)) {
        continue
    }
    $customers += @{ name = "$($first.name) $($last.name)"; email = $email }
}

$productCatalog = @{
    "home-decor" = @(
        @{ code = "VASE"; name = "Ваза для цветов"; description = "Матовая керамика с фактурной поверхностью, устойчивое дно и мягкая линия горлышка."; price = 24.90; variants = @("20 см", "30 см", "бежевая", "набор 2 шт.") }
        @{ code = "CANDLE"; name = "Подсвечник"; description = "Металлический подсвечник с широким основанием для стандартных свечей."; price = 12.50; variants = @("латунь", "чёрный", "набор 3 шт.", "на ножке") }
        @{ code = "TRAY"; name = "Поднос деревянный"; description = "Поднос из массива дуба с бортиком и льняной салфеткой в комплекте."; price = 19.90; variants = @("30×20 см", "40×28 см", "тёмный орех", "с ручками") }
        @{ code = "CLOCK"; name = "Настенные часы"; description = "Минималистичные часы с бесшумным механизмом и чёткой разметкой."; price = 27.50; variants = @("белые", "чёрные", "диаметр 25 см", "диаметр 35 см") }
        @{ code = "MIRROR"; name = "Зеркало настенное"; description = "Зеркало в тонкой металлической раме, крепление на стену в комплекте."; price = 39.00; variants = @("круглое 30 см", "круглое 45 см", "прямоугольное", "с полкой") }
    )
    "textiles" = @(
        @{ code = "PILLOW"; name = "Подушка декоративная"; description = "Чехол из плотного хлопка с потайной молнией и мягким наполнителем."; price = 15.50; variants = @("45×45 см, горчица", "45×45 см, изумруд", "50×50 см, серый", "набор 2 шт.") }
        @{ code = "BLANKET"; name = "Плед вязаный"; description = "Мягкий плед крупной вязки с бахромой, подходит для дивана и кресла."; price = 32.00; variants = @("130×170 см", "150×200 см", "серый", "молочный") }
        @{ code = "TOWEL"; name = "Полотенце вафельное"; description = "Быстросохнущее вафельное полотенце из натурального хлопка."; price = 9.90; variants = @("30×50 см", "50×90 см", "набор 2 шт.", "набор 3 шт.") }
        @{ code = "CURTAIN"; name = "Штора льняная"; description = "Штора из натурального льна с готовой подшивкой под карниз."; price = 28.50; variants = @("140×260 см", "белая", "песочная", "с подхватом") }
        @{ code = "NAPKIN"; name = "Салфетки тканевые"; description = "Набор тканевых салфеток с обработанным краем для сервировки стола."; price = 11.00; variants = @("4 шт., серые", "4 шт., бордо", "6 шт., лён", "8 шт., белые") }
    )
    "cosmetics" = @(
        @{ code = "CREAM"; name = "Крем питательный"; description = "Натуральный крем с маслом ши и витамином E для ежедневного ухода."; price = 14.90; variants = @("50 мл", "100 мл", "ночной", "дневной") }
        @{ code = "SERUM"; name = "Сыворотка"; description = "Лёгкая сыворотка с гиалуроновой кислотой и растительными экстрактами."; price = 21.50; variants = @("30 мл", "витамин C", "ночная", "для лица") }
        @{ code = "SOAP"; name = "Мыло ручной работы"; description = "Мыло холодного способа на оливковом и кокосовом маслах."; price = 5.90; variants = @("лаванда", "кедр", "морская соль", "набор 3 шт.") }
        @{ code = "BALM"; name = "Бальзам для губ"; description = "Питательный бальзам с пчелиным воском и натуральными маслами."; price = 4.50; variants = @("мёд", "мята", "ягоды", "набор 2 шт.") }
        @{ code = "SCRUB"; name = "Скраб для тела"; description = "Сахарный скраб с маслами и морской солью для мягкого отшелушивания."; price = 12.90; variants = @("кофе", "кокос", "200 мл", "300 мл") }
    )
    "jewelry" = @(
        @{ code = "EARRINGS"; name = "Серьги"; description = "Серебряные серьги ручной работы с лёгкой полировкой."; price = 28.00; variants = @("гвоздики", "кольца", "с жемчугом", "с янтарём") }
        @{ code = "NECKLACE"; name = "Колье"; description = "Колье на тонкой цепочке с регулируемой длиной и надёжной застёжкой."; price = 35.50; variants = @("серебро", "позолота", "40 см", "50 см") }
        @{ code = "BRACELET"; name = "Браслет"; description = "Плетёный браслет с металлической фурнитурой и удобной застёжкой."; price = 18.90; variants = @("серебро", "чёрный шнур", "с бусинами", "набор 2 шт.") }
        @{ code = "RING"; name = "Кольцо"; description = "Кольцо с минималистичной посадкой и гладкой полированной поверхностью."; price = 24.00; variants = @("размер 16", "размер 17", "размер 18", "серебро") }
        @{ code = "BROOCH"; name = "Брошь"; description = "Брошь из латуни с ручной патиной и булавкой с фиксатором."; price = 16.50; variants = @("лист", "цветок", "звезда", "с эмалью") }
    )
    "books" = @(
        @{ code = "NOTEBOOK"; name = "Книга в мягкой обложке"; description = "Современная проза в удобном карманном формате, белая плотная бумага."; price = 12.90; variants = @("том 1", "том 2", "том 3", "подарочное издание") }
        @{ code = "CLASSIC"; name = "Классическая литература"; description = "Издание в твёрдом переплёте с закладкой-лентой и чётким шрифтом."; price = 18.50; variants = @("роман", "сборник", "пьесы", "подарочное") }
        @{ code = "COOKBOOK"; name = "Кулинарная книга"; description = "Рецепты домашней кухни с пошаговыми описаниями и фотографиями блюд."; price = 24.90; variants = @("выпечка", "ужины", "десерты", "на каждый день") }
        @{ code = "GUIDE"; name = "Путеводитель"; description = "Карманный путеводитель с картами, маршрутами и полезными адресами."; price = 15.00; variants = @("города", "горы", "море", "выходные") }
        @{ code = "KIDS"; name = "Детская книга"; description = "Красочная книга для чтения с крупными иллюстрациями и удобным форматом."; price = 16.90; variants = @("сказки", "рассказы", "стихи", "энциклопедия") }
    )
    "pets" = @(
        @{ code = "BOWL"; name = "Миска для питомца"; description = "Керамическая миска на нескользящей основе, легко моется."; price = 12.50; variants = @("300 мл", "500 мл", "900 мл", "набор 2 шт.") }
        @{ code = "TOY"; name = "Игрушка для питомца"; description = "Мягкая игрушка для активных игр из безопасных материалов."; price = 6.90; variants = @("мяч", "канат", "пищалка", "набор 3 шт.") }
        @{ code = "BED"; name = "Лежанка для питомца"; description = "Мягкая лежанка со съёмным чехлом и нескользящим дном."; price = 34.00; variants = @("малая", "средняя", "большая", "серая") }
        @{ code = "COLLAR"; name = "Ошейник"; description = "Ошейник с регулируемой застёжкой и прочной нейлоновой лентой."; price = 9.50; variants = @("S", "M", "L", "с поводком") }
        @{ code = "BRUSH"; name = "Щётка для шерсти"; description = "Массажная щётка для ухода за шерстью и мягкого вычёсывания."; price = 11.90; variants = @("мягкая", "жёсткая", "пуходёрка", "перчатка") }
    )
    "toys" = @(
        @{ code = "WOOD"; name = "Кубики деревянные"; description = "Набор деревянных кубиков с гладкими гранями и безопасной краской."; price = 14.50; variants = @("9 шт.", "12 шт.", "с буквами", "с цифрами") }
        @{ code = "PUZZLE"; name = "Пазл"; description = "Пазл из плотного картона с точной резкой и яркой печатью."; price = 11.90; variants = @("500 деталей", "1000 деталей", "2000 деталей", "детский") }
        @{ code = "DOLL"; name = "Кукла"; description = "Кукла в нарядной одежде с аксессуарами для сюжетных игр."; price = 23.50; variants = @("25 см", "32 см", "с аксессуарами", "набор 2 шт.") }
        @{ code = "BOARD"; name = "Настольная игра"; description = "Семейная настольная игра с понятными правилами и компактной коробкой."; price = 26.00; variants = @("стратегия", "викторина", "карточная", "для компании") }
        @{ code = "CONSTRUCTOR"; name = "Конструктор"; description = "Развивающий конструктор с совместимыми деталями и схемой сборки."; price = 29.90; variants = @("100 деталей", "250 деталей", "500 деталей", "с фигурками") }
    )
    "sports" = @(
        @{ code = "MAT"; name = "Коврик для йоги"; description = "Нескользящий коврик с разметкой и удобным ремешком для переноски."; price = 21.90; variants = @("4 мм", "6 мм", "8 мм", "с ремнём") }
        @{ code = "ROPE"; name = "Скакалка"; description = "Скакалка с регулируемым тросом и нескользящими ручками."; price = 8.90; variants = @("2 м", "3 м", "скоростная", "с счётчиком") }
        @{ code = "BOTTLE"; name = "Бутылка спортивная"; description = "Бутылка без бисфенола с герметичной крышкой и мерной шкалой."; price = 11.50; variants = @("500 мл", "750 мл", "1 л", "с крышкой-поилкой") }
        @{ code = "BAND"; name = "Эспандер"; description = "Ленточный эспандер для силовых и восстановительных упражнений."; price = 7.50; variants = @("лёгкий", "средний", "сильный", "набор 3 шт.") }
        @{ code = "BAG"; name = "Сумка спортивная"; description = "Сумка для тренировок с отделением для обуви и длинным ремнём."; price = 29.00; variants = @("20 л", "30 л", "серая", "чёрная") }
    )
    "music" = @(
        @{ code = "STRINGS"; name = "Струны для гитары"; description = "Комплект струн с ярким звучанием и антикоррозийным покрытием."; price = 9.90; variants = @("акустика", "классика", "бас", "12-струнные") }
        @{ code = "CAPO"; name = "Каподастр"; description = "Металлический каподастр с пружинным механизмом и мягкими накладками."; price = 12.50; variants = @("чёрный", "серебро", "для гитары", "для укулеле") }
        @{ code = "TUNER"; name = "Тюнер"; description = "Компактный тюнер с клипсой и ярким дисплеем для точной настройки."; price = 14.90; variants = @("хроматический", "гитарный", "для укулеле", "с метрономом") }
        @{ code = "STAND"; name = "Подставка для инструмента"; description = "Складная подставка с мягкими упорами и устойчивым основанием."; price = 19.50; variants = @("для гитары", "для укулеле", "для скрипки", "настенная") }
        @{ code = "CASE"; name = "Чехол для инструмента"; description = "Чехол с мягкой подкладкой, карманом для аксессуаров и плечевым ремнём."; price = 27.00; variants = @("для гитары", "для укулеле", "для синтезатора", "водонепроницаемый") }
    )
    "lighting" = @(
        @{ code = "DESKLAMP"; name = "Настольная лампа"; description = "Лампа с регулируемой яркостью и защитой от перегрева."; price = 34.90; variants = @("белая", "чёрная", "латунь", "с USB") }
        @{ code = "GARLAND"; name = "Гирлянда"; description = "Гирлянда с тёплым светом и надёжной изоляцией провода."; price = 13.50; variants = @("3 м", "5 м", "10 м", "с пультом") }
        @{ code = "SCONCE"; name = "Бра"; description = "Стильное бра с направленным светом и креплением на стену."; price = 28.00; variants = @("белое", "чёрное", "латунь", "с абажуром") }
        @{ code = "FLOORLAMP"; name = "Торшер"; description = "Напольный светильник с устойчивой базой и тканевым плафоном."; price = 54.00; variants = @("белый", "графит", "с полкой", "регулируемый") }
        @{ code = "LEDCANDLE"; name = "Свеча LED"; description = "Декоративная LED-свеча с плавным мерцанием и таймером."; price = 7.90; variants = @("малая", "средняя", "большая", "набор 3 шт.") }
    )
    "bakery" = @(
        @{ code = "BREAD"; name = "Хлеб на закваске"; description = "Домашний хлеб на закваске с хрустящей коркой и мягким мякишем."; price = 4.90; variants = @("пшеничный", "ржаной", "с семенами", "цельнозерновой") }
        @{ code = "COOKIE"; name = "Печенье"; description = "Рассыпчатое печенье на сливочном масле, упаковано в крафт-пакет."; price = 5.50; variants = @("овсяное", "шоколадное", "имбирное", "с орехами") }
        @{ code = "GINGERBREAD"; name = "Пряник расписной"; description = "Пряник с глазурью ручной росписи и ароматными специями."; price = 3.90; variants = @("медовый", "имбирный", "с надписью", "набор 3 шт.") }
        @{ code = "MARSHMALLOW"; name = "Маршмеллоу"; description = "Воздушное маршмеллоу на желатине и натуральном сиропе."; price = 6.90; variants = @("ваниль", "клубника", "шоколад", "ассорти") }
        @{ code = "CAKE"; name = "Мини-торт"; description = "Бисквитный мини-торт с кремом и сезонной ягодой."; price = 12.50; variants = @("шоколад", "ваниль", "ягоды", "морковный") }
    )
    "pantry" = @(
        @{ code = "HONEY"; name = "Мёд натуральный"; description = "Цветочный мёд с пасеки, стеклянная банка с плотной крышкой."; price = 9.90; variants = @("250 г", "500 г", "липа", "разнотравье") }
        @{ code = "SPICES"; name = "Набор специй"; description = "Набор базовых специй в стеклянных баночках с мельницами."; price = 11.50; variants = @("5 баночек", "8 баночек", "для гриля", "для выпечки") }
        @{ code = "PASTA"; name = "Паста"; description = "Паста из твёрдых сортов пшеницы, медленная сушка."; price = 3.50; variants = @("спагетти", "пенне", "фузилли", "тальятелле") }
        @{ code = "OLIVE"; name = "Масло оливковое"; description = "Оливковое масло первого отжима в тёмной стеклянной бутылке."; price = 13.90; variants = @("250 мл", "500 мл", "750 мл", "с травами") }
        @{ code = "GRAIN"; name = "Крупа"; description = "Отборная крупа в герметичной упаковке, удобно хранить на кухне."; price = 2.90; variants = @("рис", "гречка", "булгур", "кускус") }
    )
    "flowers" = @(
        @{ code = "BOUQUET"; name = "Букет сезонный"; description = "Свежий букет сезонных цветов в крафтовой упаковке."; price = 29.00; variants = @("малый", "средний", "большой", "авторский") }
        @{ code = "PEONY"; name = "Пионы"; description = "Ароматные пионы с крепкими стеблями и свежими бутонами."; price = 25.50; variants = @("3 шт.", "5 шт.", "7 шт.", "9 шт.") }
        @{ code = "PLANT"; name = "Горшечное растение"; description = "Комнатное растение в питательном грунте, адаптировано к дому."; price = 16.90; variants = @("фикус", "монстера", "суккулент", "папоротник") }
        @{ code = "POT"; name = "Горшок для цветов"; description = "Керамический горшок с дренажным отверстием и поддоном."; price = 12.00; variants = @("12 см", "16 см", "20 см", "с поддоном") }
        @{ code = "DRIED"; name = "Сухоцветы"; description = "Композиция из сухоцветов, сохраняет вид без воды."; price = 18.50; variants = @("малая", "средняя", "настенная", "в вазе") }
    )
    "leather" = @(
        @{ code = "WALLET"; name = "Кошелёк кожаный"; description = "Кошелёк из натуральной кожи с отделениями для карт и купюр."; price = 26.50; variants = @("чёрный", "коричневый", "рыжий", "с застёжкой") }
        @{ code = "CARDHOLDER"; name = "Кардхолдер"; description = "Компактный кардхолдер с аккуратной ручной строчкой."; price = 16.90; variants = @("чёрный", "бордо", "на 4 карты", "на 6 карт") }
        @{ code = "BELT"; name = "Ремень кожаный"; description = "Ремень с латунной пряжкой и обработанным краем."; price = 24.00; variants = @("85 см", "90 см", "95 см", "100 см") }
        @{ code = "KEYCASE"; name = "Ключница"; description = "Ключница ручной работы с крепким кольцом и застёжкой."; price = 14.50; variants = @("чёрная", "коричневая", "на 4 ключа", "с брелоком") }
        @{ code = "PASSPORT"; name = "Обложка для паспорта"; description = "Кожаная обложка с мягкой подкладкой и точными прорезями."; price = 19.90; variants = @("чёрная", "коричневая", "с гравировкой", "подарочная") }
    )
    "travel" = @(
        @{ code = "SUITCASE"; name = "Чемодан"; description = "Лёгкий чемодан на четырёх колёсах с кодовым замком."; price = 79.00; variants = @("кабин", "средний", "большой", "набор 2 шт.") }
        @{ code = "ORGANIZER"; name = "Органайзер дорожный"; description = "Органайзер для мелочей с секциями и сетчатыми карманами."; price = 14.90; variants = @("для документов", "для кабелей", "для косметики", "для обуви") }
        @{ code = "POUCH"; name = "Косметичка дорожная"; description = "Водоотталкивающая косметичка с надёжной молнией."; price = 16.50; variants = @("малая", "средняя", "серая", "с ручкой") }
        @{ code = "ADAPTER"; name = "Адаптер для розеток"; description = "Универсальный переходник с защитой от перегрузки."; price = 11.90; variants = @("Европа", "Азия", "Великобритания", "универсальный") }
        @{ code = "MASK"; name = "Маска для сна"; description = "Мягкая маска для сна с регулируемым ремешком."; price = 8.50; variants = @("чёрная", "серая", "шёлковая", "с берушами") }
    )
    "art" = @(
        @{ code = "PAINT"; name = "Набор акриловых красок"; description = "Акриловые краски с яркими пигментами и плотной текстурой."; price = 18.90; variants = @("12 цветов", "18 цветов", "24 цвета", "36 цветов") }
        @{ code = "BRUSH"; name = "Набор кистей"; description = "Кисти для живописи с упругим ворсом и деревянными ручками."; price = 14.50; variants = @("синтетика", "щетина", "колонок", "набор 7 шт.") }
        @{ code = "SKETCH"; name = "Альбом для скетчей"; description = "Альбом с плотной бумагой для карандаша, маркеров и чернил."; price = 12.00; variants = @("А5", "А4", "А3", "96 листов") }
        @{ code = "CLAY"; name = "Глина для лепки"; description = "Самотвердеющая глина с мелкой текстурой, не пачкает руки."; price = 9.50; variants = @("500 г", "1 кг", "белая", "терракотовая") }
        @{ code = "MARKERS"; name = "Маркеры"; description = "Набор маркеров с насыщенными чернилами и удобным корпусом."; price = 16.90; variants = @("12 цветов", "24 цвета", "акварельные", "для скетчинга") }
    )
    "gadgets" = @(
        @{ code = "POWERBANK"; name = "Внешний аккумулятор"; description = "Компактный аккумулятор с быстрой зарядкой и индикатором остатка."; price = 34.90; variants = @("10000 мАч", "20000 мАч", "с кабелем", "белый") }
        @{ code = "HUB"; name = "USB-хаб"; description = "Хаб с несколькими портами в металлическом корпусе."; price = 27.50; variants = @("4 порта", "7 портов", "USB-C", "с HDMI") }
        @{ code = "MOUSEPAD"; name = "Коврик для мыши"; description = "Коврик с нескользящей основой и обработанными краями."; price = 12.90; variants = @("малый", "средний", "большой", "с подставкой") }
        @{ code = "CABLE"; name = "Кабель USB-C"; description = "Кабель в нейлоновой оплётке с усиленными разъёмами."; price = 9.50; variants = @("1 м", "2 м", "3 м", "с переходником") }
        @{ code = "RINGLAMP"; name = "Лампа-кольцо"; description = "Кольцевая лампа с регулируемой яркостью и креплением на штатив."; price = 29.00; variants = @("10 см", "20 см", "с штативом", "с пультом") }
    )
    "household" = @(
        @{ code = "DISH"; name = "Средство для мытья посуды"; description = "Концентрированное средство, хорошо смывает жир и не сушит руки."; price = 4.90; variants = @("500 мл", "1 л", "лимон", "хвойное") }
        @{ code = "CLEANER"; name = "Универсальное средство"; description = "Средство для уборки твёрдых поверхностей с приятным ароматом."; price = 6.50; variants = @("500 мл", "750 мл", "спрей", "концентрат") }
        @{ code = "SPONGE"; name = "Губки для посуды"; description = "Набор губок с мягким и абразивным слоями."; price = 3.50; variants = @("5 шт.", "10 шт.", "20 шт.", "с абразивом") }
        @{ code = "LAUNDRY"; name = "Мешок для стирки"; description = "Сетчатый мешок с молнией для бережной стирки."; price = 7.90; variants = @("30×40 см", "40×50 см", "набор 2 шт.", "набор 3 шт.") }
        @{ code = "STORAGE"; name = "Контейнер для хранения"; description = "Контейнер с плотной крышкой и прозрачными стенками."; price = 13.50; variants = @("5 л", "10 л", "20 л", "набор 2 шт.") }
    )
}

$priceMultipliers = @(0.90, 0.95, 1.00, 1.05, 1.10)
foreach ($seller in $sellers) {
    if (-not $seller.ContainsKey("generatedIndex")) {
        continue
    }
    $templates = $productCatalog[$seller.category]
    $perSeller = if ($seller.categoryOrdinal -eq 0) { 5 } else { 4 }
    $categorySku = $seller.category.ToUpperInvariant()
    $sellerSuffix = "{0:D2}" -f $seller.generatedIndex
    for ($itemIndex = 0; $itemIndex -lt $perSeller; $itemIndex++) {
        $template = $templates[$itemIndex % $templates.Count]
        $variantIndex = ($seller.categoryOrdinal + ($itemIndex * 3)) % $template.variants.Count
        $variant = $template.variants[$variantIndex]
        $priceMultiplier = $priceMultipliers[($seller.generatedIndex + $itemIndex) % $priceMultipliers.Count]
        $unitPrice = [Math]::Round(([double]$template.price * [double]$priceMultiplier), 2)
        $stockSeed = ($seller.generatedIndex * 7 + $itemIndex * 11) % 13
        $lowStockThreshold = 5 + (($seller.generatedIndex * 3 + $itemIndex) % 11)
        if ($stockSeed -eq 0) {
            $initialQuantity = 0
        } elseif ($stockSeed -le 2) {
            $initialQuantity = 3 + (($seller.generatedIndex + $itemIndex) % 4)
            $lowStockThreshold = $initialQuantity + 2 + (($seller.generatedIndex + $itemIndex) % 3)
        } else {
            $initialQuantity = 25 + (($seller.generatedIndex * 13 + $itemIndex * 17) % 110)
        }
        $products += @{
            sku               = "$categorySku-$($template.code)-V$($variantIndex + 1)-S$sellerSuffix"
            sellerEmail       = $seller.email
            name              = "$($template.name) — $variant"
            description       = "$($template.description) Исполнение: $variant."
            unitPrice         = $unitPrice
            initialQuantity   = $initialQuantity
            lowStockThreshold = $lowStockThreshold
        }
    }
}

if ($sellers.Count -ne 80 -or $customers.Count -ne 200 -or $products.Count -ne 340) {
    throw "Unexpected demo dataset size: sellers=$($sellers.Count), customers=$($customers.Count), products=$($products.Count)"
}
$uniqueSellerEmails = @($sellers | ForEach-Object { $_.email.ToLowerInvariant() } | Sort-Object -Unique)
if ($uniqueSellerEmails.Count -ne $sellers.Count) {
    throw "Duplicate seller emails in demo dataset"
}
$uniqueCustomerEmails = @($customers | ForEach-Object { $_.email.ToLowerInvariant() } | Sort-Object -Unique)
if ($uniqueCustomerEmails.Count -ne $customers.Count) {
    throw "Duplicate customer emails in demo dataset"
}
$uniqueProductSkus = @($products | ForEach-Object { $_.sku.ToUpperInvariant() } | Sort-Object -Unique)
if ($uniqueProductSkus.Count -ne $products.Count) {
    throw "Duplicate product SKUs in demo dataset"
}
$invalidSkus = @($products | Where-Object { $_.sku -notmatch '^[A-Z0-9][A-Z0-9_-]{1,63}$' })
if ($invalidSkus.Count -gt 0) {
    throw "Invalid product SKU in demo dataset: $($invalidSkus[0].sku)"
}

Write-Host "Вход в админку BFF: $script:BaseUrl"
Invoke-Bff -Method POST -Path "/api/admin/auth/login" -Body @{ token = $AdminToken } | Out-Null

$sellerByEmail = @{}
foreach ($seller in @(Get-AllItems -Path "/api/admin/sellers")) {
    $sellerByEmail[$seller.email.ToLowerInvariant()] = $seller
}
$custByEmail = @{}
foreach ($customer in @(Get-AllItems -Path "/api/admin/customers")) {
    $custByEmail[$customer.email.ToLowerInvariant()] = $customer
}
$productBySku = @{}
foreach ($product in @(Get-AllItems -Path "/api/admin/products")) {
    $productBySku[$product.sku.ToUpperInvariant()] = $product
}

$createdSellers = 0
foreach ($seller in $sellers) {
    $key = $seller.email.ToLowerInvariant()
    if ($sellerByEmail.ContainsKey($key)) {
        continue
    }
    $created = Invoke-Bff -Method POST -Path "/api/admin/sellers" -Body @{
        name     = $seller.name
        email    = $seller.email
        password = $script:Password
    }
    $sellerByEmail[$key] = $created
    $createdSellers++
}

$createdCustomers = 0
foreach ($customer in $customers) {
    $key = $customer.email.ToLowerInvariant()
    if ($custByEmail.ContainsKey($key)) {
        continue
    }
    $created = Invoke-Bff -Method POST -Path "/api/admin/customers" -Body @{
        email    = $customer.email
        name     = $customer.name
        password = $script:Password
    }
    $custByEmail[$key] = $created
    $createdCustomers++
}

$createdProducts = 0
foreach ($product in $products) {
    $skuKey = $product.sku.ToUpperInvariant()
    if ($productBySku.ContainsKey($skuKey)) {
        continue
    }
    $seller = $sellerByEmail[$product.sellerEmail.ToLowerInvariant()]
    if ($null -eq $seller) {
        throw "Seller not found for product $($product.sku): $($product.sellerEmail)"
    }
    $created = Invoke-Bff -Method POST -Path "/api/admin/products" -Body @{
        sku               = $product.sku
        sellerId          = $seller.sellerId
        name              = $product.name
        description       = $product.description
        unitPrice         = $product.unitPrice
        currency          = "USD"
        active            = $true
        initialQuantity   = $product.initialQuantity
        lowStockThreshold = $product.lowStockThreshold
    }
    $productBySku[$skuKey] = $created
    $createdProducts++
}

Write-Host "Готово. Создано: продавцов — $createdSellers, покупателей — $createdCustomers, товаров — $createdProducts."
Write-Host "Пароль всех учётных записей: $script:Password."
Write-Host "Примеры входа:"
Write-Host "  покупатель: anna.smirnova@example.com / $script:Password"
Write-Host "  продавец:   hello@nordic-roast.example.com / $script:Password"
