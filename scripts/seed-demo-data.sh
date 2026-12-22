#!/usr/bin/env bash
# Seeds realistic demo sellers, customers and products through the BFF admin API.
#
# Idempotent: entities are matched by seller/customer email and product SKU and skipped
# if they already exist. Seeds 80 sellers, 200 customers and 340 products (10x the
# original demo dataset) with varied names, categories, prices and stock levels.
# Every created account uses password "qwerty".
# Requires a running stack (make up), Bash 4+, curl and jq.
#
# Usage:
#   ./scripts/seed-demo-data.sh
#   ./scripts/seed-demo-data.sh --base-url http://localhost:8087 --admin-token local-admin-token

set -euo pipefail

BASE_URL="${BASE_URL:-http://localhost:8087}"
ADMIN_TOKEN="${ADMIN_TOKEN:-${BFF_ADMIN_TOKEN:-local-admin-token}}"

usage() {
  cat <<'EOF'
Usage: seed-demo-data.sh [--base-url URL] [--admin-token TOKEN]

Seeds 80 sellers, 200 customers and 340 products through the BFF admin API.
Every created account uses password "qwerty".

Options:
  -b, --base-url URL       BFF base URL (default: http://localhost:8087)
  -t, --admin-token TOKEN  BFF admin token (default: BFF_ADMIN_TOKEN or local-admin-token)
  -h, --help               Show this help
EOF
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    -b|--base-url)
      [[ $# -ge 2 ]] || { echo "Missing value for $1" >&2; exit 1; }
      BASE_URL="$2"
      shift 2
      ;;
    -t|--admin-token)
      [[ $# -ge 2 ]] || { echo "Missing value for $1" >&2; exit 1; }
      ADMIN_TOKEN="$2"
      shift 2
      ;;
    -h|--help)
      usage
      exit 0
      ;;
    *)
      echo "Unknown argument: $1" >&2
      usage >&2
      exit 1
      ;;
  esac
done

BASE_URL="${BASE_URL%/}"
PASSWORD="qwerty"

if (( BASH_VERSINFO[0] < 4 )); then
  echo "Bash 4 or newer is required." >&2
  exit 1
fi
for command_name in curl jq; do
  if ! command -v "$command_name" >/dev/null 2>&1; then
    echo "Missing required command: $command_name" >&2
    exit 1
  fi
done

TMP_DIR="$(mktemp -d)"
COOKIE_JAR="$TMP_DIR/cookies.txt"
RESPONSE_BODY="$TMP_DIR/response.json"
: > "$COOKIE_JAR"
trap 'rm -rf "$TMP_DIR"' EXIT

bff_request() {
  local method="$1"
  local path="$2"
  local body="${3-}"
  local -a curl_args=(
    -sS
    -o "$RESPONSE_BODY"
    -w '%{http_code}'
    -X "$method"
    -b "$COOKIE_JAR"
    -c "$COOKIE_JAR"
  )
  if [[ -n "$body" ]]; then
    curl_args+=(-H "Content-Type: application/json; charset=utf-8" --data-binary "$body")
  fi
  local status
  status="$(curl "${curl_args[@]}" "${BASE_URL}${path}")"
  if [[ "$status" -lt 200 || "$status" -ge 300 ]]; then
    printf '%s %s failed: HTTP %s\n' "$method" "$path" "$status" >&2
    cat "$RESPONSE_BODY" >&2
    printf '\n' >&2
    exit 1
  fi
  cat "$RESPONSE_BODY"
}

get_all_items() {
  local path="$1"
  local page=0
  local total_pages=1
  local separator payload
  while (( page < total_pages )); do
    separator='?'
    if [[ "$path" == *'?'* ]]; then
      separator='&'
    fi
    payload="$(bff_request GET "${path}${separator}page=${page}&size=100")"
    total_pages="$(jq -r '.totalPages // 0' <<< "$payload")"
    jq -c '.items[]?' <<< "$payload"
    page=$((page + 1))
  done
}

# ---- Demo data ----

# Base sellers: name|email
BASE_SELLERS=(
  "Северный Обжиг|hello@nordic-roast.example.com"
  "Чайная мастерская «Лист»|shop@list-tea.example.com"
  "Керамика и Дом|studio@keramika-home.example.com"
  "Лавка Повара|orders@lavka-povara.example.com"
  "Бумага и Тушь|hello@bumaga-tush.example.com"
  "Green Trail|team@green-trail.example.com"
  "Техно Уголок|support@techno-ugol.example.com"
  "Сад на Подоконнике|care@sad-podokonnik.example.com"
)

# Additional sellers: category|name|email (ordered by category, 4 sellers per category)
EXTRA_SELLERS=(
  "art|Кисть и Палитра|hello@kist-palitra.example.com"
  "art|Творческая Мастерская|shop@tvorcheskaya-masterskaya.example.com"
  "art|Магазин Художника|orders@artist-shop.example.com"
  "art|Графика и Краска|team@grafika-kraska.example.com"
  "bakery|Пекарня «Утро»|hello@pekarnya-utro.example.com"
  "bakery|Сладкая Мастерская|shop@sladkaya-masterskaya.example.com"
  "bakery|Пряничный Дом|orders@pryanichny-dom.example.com"
  "bakery|Кондитерская «Ваниль»|team@vanil-confectionery.example.com"
  "books|Книжный Подвал|hello@knizhny-podval.example.com"
  "books|Буквоедка|shop@bukvoedka.example.com"
  "books|Библиотека Путешественника|orders@biblioteka-puteshestviy.example.com"
  "books|Издательство Искра|team@iskra-press.example.com"
  "cosmetics|Травяная Аптека|hello@travyanaya-apteka.example.com"
  "cosmetics|Чистая Кожа|care@chistaya-kozha.example.com"
  "cosmetics|Ботаника и Масло|shop@botanika-maslo.example.com"
  "cosmetics|Минеральная Лаборатория|lab@mineral-lab.example.com"
  "flowers|Цветочная Лавка «Пион»|hello@pion-flowers.example.com"
  "flowers|Флора и Стебель|shop@flora-stebel.example.com"
  "flowers|Букетная Мастерская|orders@buket-masterskaya.example.com"
  "flowers|Сад в Доме|team@sad-v-dome.example.com"
  "gadgets|Гаджет-Лавка|hello@gadget-lavka.example.com"
  "gadgets|Провод и Порт|shop@provol-port.example.com"
  "gadgets|Умный Дом|orders@smart-home.example.com"
  "gadgets|Цифровой Уголок|team@digital-ugolok.example.com"
  "home-decor|Дом и Уют|hello@dom-i-uyut.example.com"
  "home-decor|Лавка домашних мелочей|shop@dom-melochi.example.com"
  "home-decor|Интерьерная мастерская «Уют»|studio@uyut-interior.example.com"
  "home-decor|Полка декора|orders@polka-dekora.example.com"
  "household|Чистый Дом|hello@chisty-dom.example.com"
  "household|Лавка Хозяйки|shop@lavka-hozyayki.example.com"
  "household|Бытовая Помощь|orders@bytovaya-pomosch.example.com"
  "household|Уборка и Порядок|team@uborka-poryadok.example.com"
  "jewelry|Серебряная Мастерская|hello@serebryanaya-masterskaya.example.com"
  "jewelry|Камень и Нить|shop@kamen-nit.example.com"
  "jewelry|Ювелирный Уголок|orders@yuvelirny-ugolok.example.com"
  "jewelry|Лавка Украшений «Аврора»|hello@avrora-jewelry.example.com"
  "leather|Кожевенная Мастерская|hello@kozhevnya.example.com"
  "leather|Ремень и Сумка|shop@remen-sumka.example.com"
  "leather|Мастерская «Стежок»|orders@stezhok-leather.example.com"
  "leather|Кожа и Латунь|team@kozha-latun.example.com"
  "lighting|Тёплый Свет|hello@teply-svet.example.com"
  "lighting|Лампа и Люстра|shop@lampa-lyustra.example.com"
  "lighting|Световая Мастерская|orders@svet-masterskaya.example.com"
  "lighting|Уголок Света|team@ugolok-sveta.example.com"
  "music|Музыкальный Сундук|hello@music-sunduk.example.com"
  "music|Струна и Клавиша|shop@struna-klavisha.example.com"
  "music|Лавка Винила|orders@vinyl-lavka.example.com"
  "music|Звук и Форма|team@zvuk-forma.example.com"
  "pantry|Бакалейная Лавка|hello@bakalejnaya-lavka.example.com"
  "pantry|Специи и Крупы|shop@spice-grain.example.com"
  "pantry|Медовый Ряд|orders@medovy-ryad.example.com"
  "pantry|Оливковая Ветвь|team@olive-branch.example.com"
  "pets|Хвост и Лапа|hello@hvost-lapa.example.com"
  "pets|Зоолавка «Усы»|shop@usy-zooshop.example.com"
  "pets|Пет-Маркет|orders@pet-market.example.com"
  "pets|Друзья Питомцев|care@druzya-pitomcev.example.com"
  "sports|Спорт и Воля|hello@sport-volya.example.com"
  "sports|Фитнес-Лавка|shop@fitness-lavka.example.com"
  "sports|Беговой Клуб|orders@run-club.example.com"
  "sports|Вершина Спорта|team@vershina-sporta.example.com"
  "textiles|Тёплый Текстиль|hello@teply-tekstil.example.com"
  "textiles|Льняная История|shop@ln-history.example.com"
  "textiles|Плед и Подушка|orders@pled-podushka.example.com"
  "textiles|Швейная Мануфактура|team@shveynaya-manufaktura.example.com"
  "toys|Детская Мастерская|hello@detskaya-masterskaya.example.com"
  "toys|Игрушки из Дерева|shop@wooden-toys.example.com"
  "toys|Кубик и Кукла|orders@kubik-kukla.example.com"
  "toys|Мир Настольных Игр|team@board-games-world.example.com"
  "travel|Дорога и Ветер|hello@doroga-veter.example.com"
  "travel|Чемоданное Настроение|shop@chemodan-mood.example.com"
  "travel|Туристическая Полка|orders@tourist-shelf.example.com"
  "travel|Билет в Мир|team@bilet-v-mir.example.com"
)

# Customer name pools: name|latin
FIRST_NAMES=(
  "Александр|aleksandr"
  "Алексей|aleksey"
  "Алина|alina"
  "Анастасия|anastasia"
  "Андрей|andrey"
  "Анна|anna"
  "Антон|anton"
  "Валентина|valentina"
  "Валерия|valeriya"
  "Василий|vasiliy"
  "Виктор|viktor"
  "Виктория|victoria"
  "Владимир|vladimir"
  "Галина|galina"
  "Дарья|darya"
  "Денис|denis"
  "Егор|egor"
  "Екатерина|ekaterina"
  "Елена|elena"
  "Иван|ivan"
  "Игорь|igor"
  "Илья|ilya"
  "Ирина|irina"
  "Кирилл|kirill"
  "Ксения|ksenia"
  "Лариса|larisa"
  "Максим|maksim"
  "Маргарита|margarita"
  "Марина|marina"
  "Мария|maria"
  "Михаил|mihail"
  "Наталья|natalia"
  "Никита|nikita"
  "Олег|oleg"
  "Ольга|olga"
  "Павел|pavel"
  "Полина|polina"
  "Роман|roman"
  "Светлана|svetlana"
  "Сергей|sergey"
  "Снежана|snezhana"
  "София|sofia"
  "Станислав|stanislav"
  "Татьяна|tatiana"
  "Тимур|timur"
  "Юлия|yulia"
  "Ярослав|yaroslav"
)

LAST_NAMES=(
  "Абрамова|abramova"
  "Александрова|aleksandrova"
  "Андреева|andreeva"
  "Артемьева|artemeva"
  "Белова|belova"
  "Богданова|bogdanova"
  "Васильева|vasileva"
  "Виноградова|vinogradova"
  "Воробьёва|vorobeva"
  "Григорьева|grigoreva"
  "Данилова|danilova"
  "Дмитриева|dmitrieva"
  "Егорова|egorova"
  "Ершова|ershova"
  "Жукова|zhukova"
  "Зайцева|zaytseva"
  "Захарова|zaharova"
  "Иванова|ivanova"
  "Ильина|ilina"
  "Казакова|kazakova"
  "Калинина|kalinina"
  "Карпова|karpova"
  "Киселёва|kiseleva"
  "Козлова|kozlova"
  "Комарова|komarova"
  "Королёва|koroleva"
  "Крылова|krylova"
  "Кузнецова|kuznetsova"
  "Куликова|kulikova"
  "Лебедева|lebedeva"
  "Макарова|makarova"
  "Максимова|maksimova"
  "Медведева|medvedeva"
  "Миронова|mironova"
  "Михайлова|mihaylova"
  "Морозова|morozova"
  "Назарова|nazarova"
  "Никитина|nikitina"
  "Новикова|novikova"
  "Орлова|orlova"
  "Осипова|osipova"
  "Павлова|pavlova"
  "Петрова|petrova"
  "Пономарёва|ponomareva"
  "Попова|popova"
  "Романова|romanova"
  "Семёнова|semenova"
  "Сергеева|sergeeva"
  "Сидорова|sidorova"
  "Смирнова|smirnova"
  "Соболева|soboleva"
  "Соколова|sokolova"
  "Соловьёва|soloveva"
  "Степанова|stepanova"
  "Тарасова|tarasova"
  "Тихонова|tihonova"
  "Титова|titova"
  "Фёдорова|fedorova"
  "Фомина|fomina"
  "Фролова|frolova"
  "Цветкова|cvetkova"
  "Чернова|chernova"
  "Шилова|shilova"
  "Щербакова|scherbakova"
  "Яковлева|yakovleva"
)

# Base customers: name|email
BASE_CUSTOMERS=(
  "Анна Смирнова|anna.smirnova@example.com"
  "Дмитрий Волков|dmitry.volkov@example.com"
  "Елена Морозова|elena.morozova@example.com"
  "Иван Петров|ivan.petrov@example.com"
  "Мария Кузнецова|maria.kuznetsova@example.com"
  "Сергей Соколов|sergey.sokolov@example.com"
  "Ольга Попова|olga.popova@example.com"
  "Алексей Лебедев|alexey.lebedev@example.com"
  "Татьяна Новикова|tatiana.novikova@example.com"
  "Михаил Орлов|mikhail.orlov@example.com"
  "Ксения Фёдорова|ksenia.fedorova@example.com"
  "Артём Белов|artem.belov@example.com"
  "Наталья Гусева|natalia.guseva@example.com"
  "Павел Комаров|pavel.komarov@example.com"
  "Виктория Зайцева|victoria.zaytseva@example.com"
  "Роман Тимофеев|roman.timofeev@example.com"
  "Юлия Киселёва|yulia.kiseleva@example.com"
  "Андрей Макаров|andrey.makarov@example.com"
  "София Никитина|sofia.nikitina@example.com"
  "Максим Егоров|maksim.egorov@example.com"
)

# Base products: sku|sellerEmail|name|description|unitPrice|initialQuantity|lowStockThreshold
BASE_PRODUCTS=(
  "COFFEE-ETHIOPIA-250|hello@nordic-roast.example.com|Эфиопия Иргачеффе, 250 г|Светлая обжарка. Ноты жасмина, бергамота и белого персика.|14.90|80|15"
  "COFFEE-KENYA-AA-250|hello@nordic-roast.example.com|Кения AA, 250 г|Яркая кислотность, ноты чёрной смородины и грейпфрута.|16.50|60|12"
  "COFFEE-BRAZIL-500|hello@nordic-roast.example.com|Бразилия Серрадо, 500 г|Средняя обжарка. Молочный шоколад, орех и карамель.|19.90|45|10"
  "COFFEE-DECAFF-250|hello@nordic-roast.example.com|Колумбия декаф, 250 г|Бескофеиновая арабика с нотами какао и сухофруктов.|15.90|7|10"
  "COFFEE-POUR-OVER-SET|hello@nordic-roast.example.com|Набор для пуровера|Керамическая воронка, 100 фильтров и мерная ложка.|24.50|25|5"
  "TEA-SENCHA-100|shop@list-tea.example.com|Сенча, 100 г|Японский зелёный чай с травянистыми и морскими нотами.|11.50|70|15"
  "TEA-ASSAM-150|shop@list-tea.example.com|Ассам, 150 г|Плотный чёрный чай с солодовыми нотами, хорошо сочетается с молоком.|9.90|55|10"
  "TEA-EARL-GREY-100|shop@list-tea.example.com|Эрл Грей, 100 г|Классический чёрный чай с бергамотом и цитрусовой цедрой.|10.50|40|10"
  "TEA-MATCHA-50|shop@list-tea.example.com|Матча церемониальная, 50 г|Церемониальный сорт матчи: сливочный вкус и яркий зелёный цвет.|18.90|30|6"
  "TEA-HERBAL-SET|shop@list-tea.example.com|Набор травяных чаёв, 5 видов|Мята, ромашка, липа, иван-чай и чабрец в отдельной упаковке.|21.00|18|5"
  "CERAMIC-MUG-CLAY|studio@keramika-home.example.com|Кружка ручной работы «Глина»|Глазурованная керамика, объём 350 мл. Подходит для кофе и чая.|13.50|50|10"
  "CERAMIC-TEAPOT-800|studio@keramika-home.example.com|Чайник керамический, 0,8 л|Ручная работа, внутренняя эмаль и съёмное ситечко из нержавеющей стали.|29.90|22|5"
  "CERAMIC-PLATES-4|studio@keramika-home.example.com|Набор тарелок, 4 шт.|Тарелки диаметром 23 см для повседневной сервировки. Можно мыть в посудомойке.|34.00|16|4"
  "CERAMIC-VASE-AMBER|studio@keramika-home.example.com|Ваза для сухоцветов «Янтарь»|Матовая керамика медового оттенка, высота 18 см.|17.50|28|5"
  "KITCHEN-CAST-IRON-26|orders@lavka-povara.example.com|Чугунная сковорода, 26 см|Толстые стенки и ровный прогрев для стейков и домашних ужинов.|44.90|20|5"
  "KITCHEN-CHEF-KNIFE-20|orders@lavka-povara.example.com|Нож шеф-повара, 20 см|Кованая нержавеющая сталь и эргономичная рукоять из бука.|32.50|24|6"
  "KITCHEN-OAK-BOARD|orders@lavka-povara.example.com|Разделочная доска из дуба|Массив дуба, размер 38×25 см, обработана льняным маслом.|23.00|40|8"
  "KITCHEN-THERMOMETER|orders@lavka-povara.example.com|Термометр для мяса|Механический термометр с диапазоном от 0 до 120 °C.|12.90|35|8"
  "PAPER-NOTEBOOK-A5|hello@bumaga-tush.example.com|Блокнот в точку, А5|96 страниц плотной бумаги, твёрдая обложка, закладка-лента.|7.90|90|20"
  "PAPER-GEL-PENS-6|hello@bumaga-tush.example.com|Набор гелевых ручек, 6 шт.|Цвета: чёрный, синий, красный, зелёный, фиолетовый и бирюзовый.|6.50|75|15"
  "PAPER-PLANNER-2027|hello@bumaga-tush.example.com|Ежедневник на 2027 год|Недатированный блок с разворотами по неделям и наклейками.|14.50|45|10"
  "PAPER-KRAFT-ENVELOPES|hello@bumaga-tush.example.com|Крафт-конверты, 20 шт.|Плотный крафт без кислоты, клеевой клапан, формат C5.|5.90|110|20"
  "TRAIL-THERMO-MUG-450|team@green-trail.example.com|Термокружка, 450 мл|Двойная стенка из нержавеющей стали, герметичная крышка.|18.90|48|10"
  "TRAIL-BACKPACK-18|team@green-trail.example.com|Городской рюкзак, 18 л|Переработанный полиэстер, отделение для ноутбука 14 дюймов, дождевик в комплекте.|42.00|17|4"
  "TRAIL-BOTTLE-750|team@green-trail.example.com|Многоразовая бутылка, 750 мл|Бутылка из переработанной стали с широким горлышком.|14.90|65|12"
  "TRAIL-FRUIT-BAGS|team@green-trail.example.com|Набор эко-мешочков для фруктов|Три многоразовых мешочка из органического хлопка разных размеров.|8.90|80|15"
  "TECH-USB-C-CABLE-2M|support@techno-ugol.example.com|Кабель USB-C, 2 м|Нейлоновая оплётка и поддержка зарядки до 60 Вт.|9.90|100|20"
  "TECH-WIRELESS-CHARGER|support@techno-ugol.example.com|Беспроводная зарядка, 15 Вт|Компактная площадка с индикатором и защитой от перегрева.|24.90|38|8"
  "TECH-LAPTOP-STAND|support@techno-ugol.example.com|Подставка для ноутбука|Алюминиевая подставка с регулируемым наклоном для экранов 11–16 дюймов.|27.50|26|6"
  "TECH-LED-DESK-LAMP|support@techno-ugol.example.com|Настольная LED-лампа|Три режима цветовой температуры и плавная регулировка яркости.|31.90|19|5"
  "GARDEN-SELF-WATER-POTS|care@sad-podokonnik.example.com|Набор горшков с автополивом|Три горшка диаметром 14, 16 и 18 см с резервуаром для воды.|16.90|42|8"
  "GARDEN-SOIL-5L|care@sad-podokonnik.example.com|Грунт универсальный, 5 л|Рыхлый торфяной грунт с перлитом для комнатных растений.|6.90|55|10"
  "GARDEN-SPRAYER-1L|care@sad-podokonnik.example.com|Опрыскиватель, 1 л|Ручной помповый опрыскиватель с регулируемой форсункой.|11.90|30|6"
  "GARDEN-BASIL-SEEDS|care@sad-podokonnik.example.com|Семена базилика|Сорт с крупными ароматными листьями, 50 семян.|3.90|120|20"
)

# Product templates: category|code|name|description|price|variants (semicolon-separated)
PRODUCT_CATALOG=(
  "art|PAINT|Набор акриловых красок|Акриловые краски с яркими пигментами и плотной текстурой.|18.90|12 цветов;18 цветов;24 цвета;36 цветов"
  "art|BRUSH|Набор кистей|Кисти для живописи с упругим ворсом и деревянными ручками.|14.50|синтетика;щетина;колонок;набор 7 шт."
  "art|SKETCH|Альбом для скетчей|Альбом с плотной бумагой для карандаша, маркеров и чернил.|12.00|А5;А4;А3;96 листов"
  "art|CLAY|Глина для лепки|Самотвердеющая глина с мелкой текстурой, не пачкает руки.|9.50|500 г;1 кг;белая;терракотовая"
  "art|MARKERS|Маркеры|Набор маркеров с насыщенными чернилами и удобным корпусом.|16.90|12 цветов;24 цвета;акварельные;для скетчинга"
  "bakery|BREAD|Хлеб на закваске|Домашний хлеб на закваске с хрустящей коркой и мягким мякишем.|4.90|пшеничный;ржаной;с семенами;цельнозерновой"
  "bakery|COOKIE|Печенье|Рассыпчатое печенье на сливочном масле, упаковано в крафт-пакет.|5.50|овсяное;шоколадное;имбирное;с орехами"
  "bakery|GINGERBREAD|Пряник расписной|Пряник с глазурью ручной росписи и ароматными специями.|3.90|медовый;имбирный;с надписью;набор 3 шт."
  "bakery|MARSHMALLOW|Маршмеллоу|Воздушное маршмеллоу на желатине и натуральном сиропе.|6.90|ваниль;клубника;шоколад;ассорти"
  "bakery|CAKE|Мини-торт|Бисквитный мини-торт с кремом и сезонной ягодой.|12.50|шоколад;ваниль;ягоды;морковный"
  "books|NOTEBOOK|Книга в мягкой обложке|Современная проза в удобном карманном формате, белая плотная бумага.|12.90|том 1;том 2;том 3;подарочное издание"
  "books|CLASSIC|Классическая литература|Издание в твёрдом переплёте с закладкой-лентой и чётким шрифтом.|18.50|роман;сборник;пьесы;подарочное"
  "books|COOKBOOK|Кулинарная книга|Рецепты домашней кухни с пошаговыми описаниями и фотографиями блюд.|24.90|выпечка;ужины;десерты;на каждый день"
  "books|GUIDE|Путеводитель|Карманный путеводитель с картами, маршрутами и полезными адресами.|15.00|города;горы;море;выходные"
  "books|KIDS|Детская книга|Красочная книга для чтения с крупными иллюстрациями и удобным форматом.|16.90|сказки;рассказы;стихи;энциклопедия"
  "cosmetics|CREAM|Крем питательный|Натуральный крем с маслом ши и витамином E для ежедневного ухода.|14.90|50 мл;100 мл;ночной;дневной"
  "cosmetics|SERUM|Сыворотка|Лёгкая сыворотка с гиалуроновой кислотой и растительными экстрактами.|21.50|30 мл;витамин C;ночная;для лица"
  "cosmetics|SOAP|Мыло ручной работы|Мыло холодного способа на оливковом и кокосовом маслах.|5.90|лаванда;кедр;морская соль;набор 3 шт."
  "cosmetics|BALM|Бальзам для губ|Питательный бальзам с пчелиным воском и натуральными маслами.|4.50|мёд;мята;ягоды;набор 2 шт."
  "cosmetics|SCRUB|Скраб для тела|Сахарный скраб с маслами и морской солью для мягкого отшелушивания.|12.90|кофе;кокос;200 мл;300 мл"
  "flowers|BOUQUET|Букет сезонный|Свежий букет сезонных цветов в крафтовой упаковке.|29.00|малый;средний;большой;авторский"
  "flowers|PEONY|Пионы|Ароматные пионы с крепкими стеблями и свежими бутонами.|25.50|3 шт.;5 шт.;7 шт.;9 шт."
  "flowers|PLANT|Горшечное растение|Комнатное растение в питательном грунте, адаптировано к дому.|16.90|фикус;монстера;суккулент;папоротник"
  "flowers|POT|Горшок для цветов|Керамический горшок с дренажным отверстием и поддоном.|12.00|12 см;16 см;20 см;с поддоном"
  "flowers|DRIED|Сухоцветы|Композиция из сухоцветов, сохраняет вид без воды.|18.50|малая;средняя;настенная;в вазе"
  "gadgets|POWERBANK|Внешний аккумулятор|Компактный аккумулятор с быстрой зарядкой и индикатором остатка.|34.90|10000 мАч;20000 мАч;с кабелем;белый"
  "gadgets|HUB|USB-хаб|Хаб с несколькими портами в металлическом корпусе.|27.50|4 порта;7 портов;USB-C;с HDMI"
  "gadgets|MOUSEPAD|Коврик для мыши|Коврик с нескользящей основой и обработанными краями.|12.90|малый;средний;большой;с подставкой"
  "gadgets|CABLE|Кабель USB-C|Кабель в нейлоновой оплётке с усиленными разъёмами.|9.50|1 м;2 м;3 м;с переходником"
  "gadgets|RINGLAMP|Лампа-кольцо|Кольцевая лампа с регулируемой яркостью и креплением на штатив.|29.00|10 см;20 см;с штативом;с пультом"
  "home-decor|VASE|Ваза для цветов|Матовая керамика с фактурной поверхностью, устойчивое дно и мягкая линия горлышка.|24.90|20 см;30 см;бежевая;набор 2 шт."
  "home-decor|CANDLE|Подсвечник|Металлический подсвечник с широким основанием для стандартных свечей.|12.50|латунь;чёрный;набор 3 шт.;на ножке"
  "home-decor|TRAY|Поднос деревянный|Поднос из массива дуба с бортиком и льняной салфеткой в комплекте.|19.90|30×20 см;40×28 см;тёмный орех;с ручками"
  "home-decor|CLOCK|Настенные часы|Минималистичные часы с бесшумным механизмом и чёткой разметкой.|27.50|белые;чёрные;диаметр 25 см;диаметр 35 см"
  "home-decor|MIRROR|Зеркало настенное|Зеркало в тонкой металлической раме, крепление на стену в комплекте.|39.00|круглое 30 см;круглое 45 см;прямоугольное;с полкой"
  "household|DISH|Средство для мытья посуды|Концентрированное средство, хорошо смывает жир и не сушит руки.|4.90|500 мл;1 л;лимон;хвойное"
  "household|CLEANER|Универсальное средство|Средство для уборки твёрдых поверхностей с приятным ароматом.|6.50|500 мл;750 мл;спрей;концентрат"
  "household|SPONGE|Губки для посуды|Набор губок с мягким и абразивным слоями.|3.50|5 шт.;10 шт.;20 шт.;с абразивом"
  "household|LAUNDRY|Мешок для стирки|Сетчатый мешок с молнией для бережной стирки.|7.90|30×40 см;40×50 см;набор 2 шт.;набор 3 шт."
  "household|STORAGE|Контейнер для хранения|Контейнер с плотной крышкой и прозрачными стенками.|13.50|5 л;10 л;20 л;набор 2 шт."
  "jewelry|EARRINGS|Серьги|Серебряные серьги ручной работы с лёгкой полировкой.|28.00|гвоздики;кольца;с жемчугом;с янтарём"
  "jewelry|NECKLACE|Колье|Колье на тонкой цепочке с регулируемой длиной и надёжной застёжкой.|35.50|серебро;позолота;40 см;50 см"
  "jewelry|BRACELET|Браслет|Плетёный браслет с металлической фурнитурой и удобной застёжкой.|18.90|серебро;чёрный шнур;с бусинами;набор 2 шт."
  "jewelry|RING|Кольцо|Кольцо с минималистичной посадкой и гладкой полированной поверхностью.|24.00|размер 16;размер 17;размер 18;серебро"
  "jewelry|BROOCH|Брошь|Брошь из латуни с ручной патиной и булавкой с фиксатором.|16.50|лист;цветок;звезда;с эмалью"
  "leather|WALLET|Кошелёк кожаный|Кошелёк из натуральной кожи с отделениями для карт и купюр.|26.50|чёрный;коричневый;рыжий;с застёжкой"
  "leather|CARDHOLDER|Кардхолдер|Компактный кардхолдер с аккуратной ручной строчкой.|16.90|чёрный;бордо;на 4 карты;на 6 карт"
  "leather|BELT|Ремень кожаный|Ремень с латунной пряжкой и обработанным краем.|24.00|85 см;90 см;95 см;100 см"
  "leather|KEYCASE|Ключница|Ключница ручной работы с крепким кольцом и застёжкой.|14.50|чёрная;коричневая;на 4 ключа;с брелоком"
  "leather|PASSPORT|Обложка для паспорта|Кожаная обложка с мягкой подкладкой и точными прорезями.|19.90|чёрная;коричневая;с гравировкой;подарочная"
  "lighting|DESKLAMP|Настольная лампа|Лампа с регулируемой яркостью и защитой от перегрева.|34.90|белая;чёрная;латунь;с USB"
  "lighting|GARLAND|Гирлянда|Гирлянда с тёплым светом и надёжной изоляцией провода.|13.50|3 м;5 м;10 м;с пультом"
  "lighting|SCONCE|Бра|Стильное бра с направленным светом и креплением на стену.|28.00|белое;чёрное;латунь;с абажуром"
  "lighting|FLOORLAMP|Торшер|Напольный светильник с устойчивой базой и тканевым плафоном.|54.00|белый;графит;с полкой;регулируемый"
  "lighting|LEDCANDLE|Свеча LED|Декоративная LED-свеча с плавным мерцанием и таймером.|7.90|малая;средняя;большая;набор 3 шт."
  "music|STRINGS|Струны для гитары|Комплект струн с ярким звучанием и антикоррозийным покрытием.|9.90|акустика;классика;бас;12-струнные"
  "music|CAPO|Каподастр|Металлический каподастр с пружинным механизмом и мягкими накладками.|12.50|чёрный;серебро;для гитары;для укулеле"
  "music|TUNER|Тюнер|Компактный тюнер с клипсой и ярким дисплеем для точной настройки.|14.90|хроматический;гитарный;для укулеле;с метрономом"
  "music|STAND|Подставка для инструмента|Складная подставка с мягкими упорами и устойчивым основанием.|19.50|для гитары;для укулеле;для скрипки;настенная"
  "music|CASE|Чехол для инструмента|Чехол с мягкой подкладкой, карманом для аксессуаров и плечевым ремнём.|27.00|для гитары;для укулеле;для синтезатора;водонепроницаемый"
  "pantry|HONEY|Мёд натуральный|Цветочный мёд с пасеки, стеклянная банка с плотной крышкой.|9.90|250 г;500 г;липа;разнотравье"
  "pantry|SPICES|Набор специй|Набор базовых специй в стеклянных баночках с мельницами.|11.50|5 баночек;8 баночек;для гриля;для выпечки"
  "pantry|PASTA|Паста|Паста из твёрдых сортов пшеницы, медленная сушка.|3.50|спагетти;пенне;фузилли;тальятелле"
  "pantry|OLIVE|Масло оливковое|Оливковое масло первого отжима в тёмной стеклянной бутылке.|13.90|250 мл;500 мл;750 мл;с травами"
  "pantry|GRAIN|Крупа|Отборная крупа в герметичной упаковке, удобно хранить на кухне.|2.90|рис;гречка;булгур;кускус"
  "pets|BOWL|Миска для питомца|Керамическая миска на нескользящей основе, легко моется.|12.50|300 мл;500 мл;900 мл;набор 2 шт."
  "pets|TOY|Игрушка для питомца|Мягкая игрушка для активных игр из безопасных материалов.|6.90|мяч;канат;пищалка;набор 3 шт."
  "pets|BED|Лежанка для питомца|Мягкая лежанка со съёмным чехлом и нескользящим дном.|34.00|малая;средняя;большая;серая"
  "pets|COLLAR|Ошейник|Ошейник с регулируемой застёжкой и прочной нейлоновой лентой.|9.50|S;M;L;с поводком"
  "pets|BRUSH|Щётка для шерсти|Массажная щётка для ухода за шерстью и мягкого вычёсывания.|11.90|мягкая;жёсткая;пуходёрка;перчатка"
  "sports|MAT|Коврик для йоги|Нескользящий коврик с разметкой и удобным ремешком для переноски.|21.90|4 мм;6 мм;8 мм;с ремнём"
  "sports|ROPE|Скакалка|Скакалка с регулируемым тросом и нескользящими ручками.|8.90|2 м;3 м;скоростная;с счётчиком"
  "sports|BOTTLE|Бутылка спортивная|Бутылка без бисфенола с герметичной крышкой и мерной шкалой.|11.50|500 мл;750 мл;1 л;с крышкой-поилкой"
  "sports|BAND|Эспандер|Ленточный эспандер для силовых и восстановительных упражнений.|7.50|лёгкий;средний;сильный;набор 3 шт."
  "sports|BAG|Сумка спортивная|Сумка для тренировок с отделением для обуви и длинным ремнём.|29.00|20 л;30 л;серая;чёрная"
  "textiles|PILLOW|Подушка декоративная|Чехол из плотного хлопка с потайной молнией и мягким наполнителем.|15.50|45×45 см, горчица;45×45 см, изумруд;50×50 см, серый;набор 2 шт."
  "textiles|BLANKET|Плед вязаный|Мягкий плед крупной вязки с бахромой, подходит для дивана и кресла.|32.00|130×170 см;150×200 см;серый;молочный"
  "textiles|TOWEL|Полотенце вафельное|Быстросохнущее вафельное полотенце из натурального хлопка.|9.90|30×50 см;50×90 см;набор 2 шт.;набор 3 шт."
  "textiles|CURTAIN|Штора льняная|Штора из натурального льна с готовой подшивкой под карниз.|28.50|140×260 см;белая;песочная;с подхватом"
  "textiles|NAPKIN|Салфетки тканевые|Набор тканевых салфеток с обработанным краем для сервировки стола.|11.00|4 шт., серые;4 шт., бордо;6 шт., лён;8 шт., белые"
  "toys|WOOD|Кубики деревянные|Набор деревянных кубиков с гладкими гранями и безопасной краской.|14.50|9 шт.;12 шт.;с буквами;с цифрами"
  "toys|PUZZLE|Пазл|Пазл из плотного картона с точной резкой и яркой печатью.|11.90|500 деталей;1000 деталей;2000 деталей;детский"
  "toys|DOLL|Кукла|Кукла в нарядной одежде с аксессуарами для сюжетных игр.|23.50|25 см;32 см;с аксессуарами;набор 2 шт."
  "toys|BOARD|Настольная игра|Семейная настольная игра с понятными правилами и компактной коробкой.|26.00|стратегия;викторина;карточная;для компании"
  "toys|CONSTRUCTOR|Конструктор|Развивающий конструктор с совместимыми деталями и схемой сборки.|29.90|100 деталей;250 деталей;500 деталей;с фигурками"
  "travel|SUITCASE|Чемодан|Лёгкий чемодан на четырёх колёсах с кодовым замком.|79.00|кабин;средний;большой;набор 2 шт."
  "travel|ORGANIZER|Органайзер дорожный|Органайзер для мелочей с секциями и сетчатыми карманами.|14.90|для документов;для кабелей;для косметики;для обуви"
  "travel|POUCH|Косметичка дорожная|Водоотталкивающая косметичка с надёжной молнией.|16.50|малая;средняя;серая;с ручкой"
  "travel|ADAPTER|Адаптер для розеток|Универсальный переходник с защитой от перегрузки.|11.90|Европа;Азия;Великобритания;универсальный"
  "travel|MASK|Маска для сна|Мягкая маска для сна с регулируемым ремешком.|8.50|чёрная;серая;шёлковая;с берушами"
)

# ---- Build dataset: 80 sellers, 200 customers, 340 products ----

SELLER_NAMES=()
SELLER_EMAILS=()
SELLER_CATEGORIES=()
SELLER_CATEGORY_ORDINALS=()
SELLER_GENERATED_INDEXES=()

for line in "${BASE_SELLERS[@]}"; do
  IFS='|' read -r name email <<< "$line"
  SELLER_NAMES+=("$name")
  SELLER_EMAILS+=("$email")
  SELLER_CATEGORIES+=("")
  SELLER_CATEGORY_ORDINALS+=(0)
  SELLER_GENERATED_INDEXES+=(0)
done

generated_seller_count=0
previous_category=''
category_ordinal=0
for line in "${EXTRA_SELLERS[@]}"; do
  IFS='|' read -r category name email <<< "$line"
  if [[ "$category" != "$previous_category" ]]; then
    category_ordinal=0
    previous_category="$category"
  fi
  generated_seller_count=$((generated_seller_count + 1))
  SELLER_NAMES+=("$name")
  SELLER_EMAILS+=("$email")
  SELLER_CATEGORIES+=("$category")
  SELLER_CATEGORY_ORDINALS+=("$category_ordinal")
  SELLER_GENERATED_INDEXES+=("$generated_seller_count")
  category_ordinal=$((category_ordinal + 1))
done

CUSTOMERS=("${BASE_CUSTOMERS[@]}")
declare -A customer_email_seen=()
for line in "${CUSTOMERS[@]}"; do
  IFS='|' read -r _customer_name email <<< "$line"
  customer_email_seen["${email,,}"]=1
done

customer_attempt=0
while (( ${#CUSTOMERS[@]} < 200 )); do
  first_index=$(( customer_attempt % ${#FIRST_NAMES[@]} ))
  IFS='|' read -r first_name first_latin <<< "${FIRST_NAMES[$first_index]}"
  cycle=$(( customer_attempt / ${#FIRST_NAMES[@]} ))
  last_index=$(( (customer_attempt * 17 + cycle * 23) % ${#LAST_NAMES[@]} ))
  IFS='|' read -r last_name last_latin <<< "${LAST_NAMES[$last_index]}"
  customer_attempt=$((customer_attempt + 1))
  email="${first_latin}.${last_latin}@example.com"
  key="${email,,}"
  if [[ -n "${customer_email_seen[$key]+x}" ]]; then
    continue
  fi
  customer_email_seen["$key"]=1
  CUSTOMERS+=("${first_name} ${last_name}|${email}")
done

declare -A catalog_by_category=()
for line in "${PRODUCT_CATALOG[@]}"; do
  category="${line%%|*}"
  if [[ -n "${catalog_by_category[$category]+x}" ]]; then
    catalog_by_category["$category"]+=$'\n'"$line"
  else
    catalog_by_category["$category"]="$line"
  fi
done

PRODUCTS=("${BASE_PRODUCTS[@]}")
# Price multipliers in hundredths: 0.90, 0.95, 1.00, 1.05, 1.10
PRICE_MULTIPLIERS=(90 95 100 105 110)

for seller_index in "${!SELLER_EMAILS[@]}"; do
  generated_index="${SELLER_GENERATED_INDEXES[$seller_index]}"
  if (( generated_index == 0 )); then
    continue
  fi
  category="${SELLER_CATEGORIES[$seller_index]}"
  ordinal="${SELLER_CATEGORY_ORDINALS[$seller_index]}"
  seller_email="${SELLER_EMAILS[$seller_index]}"
  mapfile -t templates <<< "${catalog_by_category[$category]}"
  products_per_seller=4
  if (( ordinal == 0 )); then
    products_per_seller=5
  fi
  category_sku="${category^^}"
  seller_suffix="$(printf '%02d' "$generated_index")"
  for (( item_index = 0; item_index < products_per_seller; item_index++ )); do
    template="${templates[$((item_index % ${#templates[@]}))]}"
    IFS='|' read -r _template_category code template_name template_description template_price variants <<< "$template"
    IFS=';' read -r -a variant_list <<< "$variants"
    variant_index=$(( (ordinal + item_index * 3) % ${#variant_list[@]} ))
    variant="${variant_list[$variant_index]}"
    multiplier="${PRICE_MULTIPLIERS[$(( (generated_index + item_index) % ${#PRICE_MULTIPLIERS[@]} ))]}"
    price_cents=$((10#${template_price//./}))
    product_hundredths=$((price_cents * multiplier))
    rounded_cents=$((product_hundredths / 100))
    remainder=$((product_hundredths % 100))
    if (( remainder > 50 || (remainder == 50 && rounded_cents % 2 == 1) )); then
      rounded_cents=$((rounded_cents + 1))
    fi
    unit_price="$(printf '%d.%02d' $((rounded_cents / 100)) $((rounded_cents % 100)))"
    stock_seed=$(( (generated_index * 7 + item_index * 11) % 13 ))
    low_stock_threshold=$(( 5 + (generated_index * 3 + item_index) % 11 ))
    if (( stock_seed == 0 )); then
      initial_quantity=0
    elif (( stock_seed <= 2 )); then
      initial_quantity=$(( 3 + (generated_index + item_index) % 4 ))
      low_stock_threshold=$(( initial_quantity + 2 + (generated_index + item_index) % 3 ))
    else
      initial_quantity=$(( 25 + (generated_index * 13 + item_index * 17) % 110 ))
    fi
    sku="${category_sku}-${code}-V$((variant_index + 1))-S${seller_suffix}"
    product_name="${template_name} — ${variant}"
    product_description="${template_description} Исполнение: ${variant}."
    PRODUCTS+=("${sku}|${seller_email}|${product_name}|${product_description}|${unit_price}|${initial_quantity}|${low_stock_threshold}")
  done
done

if (( ${#SELLER_EMAILS[@]} != 80 || ${#CUSTOMERS[@]} != 200 || ${#PRODUCTS[@]} != 340 )); then
  echo "Unexpected demo dataset size: sellers=${#SELLER_EMAILS[@]}, customers=${#CUSTOMERS[@]}, products=${#PRODUCTS[@]}" >&2
  exit 1
fi

declare -A unique_seller_emails=()
for email in "${SELLER_EMAILS[@]}"; do
  key="${email,,}"
  if [[ -n "${unique_seller_emails[$key]+x}" ]]; then
    echo "Duplicate seller email in demo dataset: $email" >&2
    exit 1
  fi
  unique_seller_emails["$key"]=1
done

declare -A unique_customer_emails=()
for line in "${CUSTOMERS[@]}"; do
  IFS='|' read -r _customer_name email <<< "$line"
  key="${email,,}"
  if [[ -n "${unique_customer_emails[$key]+x}" ]]; then
    echo "Duplicate customer email in demo dataset: $email" >&2
    exit 1
  fi
  unique_customer_emails["$key"]=1
done

declare -A unique_product_skus=()
for line in "${PRODUCTS[@]}"; do
  sku="${line%%|*}"
  if [[ -n "${unique_product_skus[$sku]+x}" ]]; then
    echo "Duplicate product SKU in demo dataset: $sku" >&2
    exit 1
  fi
  if [[ ! "$sku" =~ ^[A-Z0-9][A-Z0-9_-]{1,63}$ ]]; then
    echo "Invalid product SKU in demo dataset: $sku" >&2
    exit 1
  fi
  unique_product_skus["$sku"]=1
done

# ---- Sync through the BFF admin API ----

echo "Вход в админку BFF: $BASE_URL"
LOGIN_BODY="$(jq -nc --arg token "$ADMIN_TOKEN" '{token: $token}')"
bff_request POST "/api/admin/auth/login" "$LOGIN_BODY" >/dev/null

declare -A seller_by_email=()
get_all_items "/api/admin/sellers" \
  | jq -r '[(.email | ascii_downcase), .sellerId] | @tsv' > "$TMP_DIR/sellers.tsv"
while IFS=$'\t' read -r email seller_id; do
  if [[ -n "$email" ]]; then
    seller_by_email["$email"]="$seller_id"
  fi
done < "$TMP_DIR/sellers.tsv"

declare -A customer_by_email=()
get_all_items "/api/admin/customers" \
  | jq -r '.email | ascii_downcase' > "$TMP_DIR/customers.txt"
while IFS= read -r email; do
  if [[ -n "$email" ]]; then
    customer_by_email["$email"]=1
  fi
done < "$TMP_DIR/customers.txt"

declare -A product_by_sku=()
get_all_items "/api/admin/products" \
  | jq -r '.sku | ascii_upcase' > "$TMP_DIR/products.txt"
while IFS= read -r sku; do
  if [[ -n "$sku" ]]; then
    product_by_sku["$sku"]=1
  fi
done < "$TMP_DIR/products.txt"

created_sellers=0
for index in "${!SELLER_EMAILS[@]}"; do
  email="${SELLER_EMAILS[$index]}"
  key="${email,,}"
  if [[ -n "${seller_by_email[$key]+x}" ]]; then
    continue
  fi
  body="$(jq -nc \
    --arg name "${SELLER_NAMES[$index]}" \
    --arg email "$email" \
    --arg password "$PASSWORD" \
    '{name: $name, email: $email, password: $password}')"
  created="$(bff_request POST "/api/admin/sellers" "$body")"
  seller_id="$(jq -r '.sellerId' <<< "$created")"
  seller_by_email["$key"]="$seller_id"
  created_sellers=$((created_sellers + 1))
done

created_customers=0
for line in "${CUSTOMERS[@]}"; do
  IFS='|' read -r customer_name email <<< "$line"
  key="${email,,}"
  if [[ -n "${customer_by_email[$key]+x}" ]]; then
    continue
  fi
  body="$(jq -nc \
    --arg email "$email" \
    --arg name "$customer_name" \
    --arg password "$PASSWORD" \
    '{email: $email, name: $name, password: $password}')"
  bff_request POST "/api/admin/customers" "$body" >/dev/null
  customer_by_email["$key"]=1
  created_customers=$((created_customers + 1))
done

created_products=0
for line in "${PRODUCTS[@]}"; do
  IFS='|' read -r sku seller_email product_name product_description unit_price initial_quantity low_stock_threshold <<< "$line"
  key="${sku^^}"
  if [[ -n "${product_by_sku[$key]+x}" ]]; then
    continue
  fi
  seller_key="${seller_email,,}"
  if [[ -z "${seller_by_email[$seller_key]+x}" ]]; then
    echo "Seller not found for product $sku: $seller_email" >&2
    exit 1
  fi
  seller_id="${seller_by_email[$seller_key]}"
  body="$(jq -nc \
    --arg sku "$sku" \
    --arg sellerId "$seller_id" \
    --arg name "$product_name" \
    --arg description "$product_description" \
    --argjson unitPrice "$unit_price" \
    --argjson initialQuantity "$initial_quantity" \
    --argjson lowStockThreshold "$low_stock_threshold" \
    '{sku: $sku, sellerId: $sellerId, name: $name, description: $description, unitPrice: $unitPrice, currency: "USD", active: true, initialQuantity: $initialQuantity, lowStockThreshold: $lowStockThreshold}')"
  bff_request POST "/api/admin/products" "$body" >/dev/null
  product_by_sku["$key"]=1
  created_products=$((created_products + 1))
done

echo "Готово. Создано: продавцов — $created_sellers, покупателей — $created_customers, товаров — $created_products."
echo "Пароль всех учётных записей: $PASSWORD."
echo "Примеры входа:"
echo "  покупатель: anna.smirnova@example.com / $PASSWORD"
echo "  продавец:   hello@nordic-roast.example.com / $PASSWORD"
