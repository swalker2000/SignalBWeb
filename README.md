# SignalB

Система телеметрии автопарка: организации, автомобили, показания CAN/OBD, графики и алерты.

Телефон водителя читает Bluetooth-сканер OBD, берёт геопозицию с GPS и передаёт данные на сервер. Кабинет показывает id автомобиля, график любого показания за период, карту автомобилей организации и список машин, по которым сработал порог.

## Стек

- Kotlin, Spring Boot, PostgreSQL
- Кабинет на статических страницах
- Android-приложение в соседней папке `../SignalBAndroid`
- Telegram-бот для регистрации; внешний трафик бота идёт через отдельный шлюз

## Запуск одной командой

1. Скопируйте `.env.example` в `.env` и задайте пароли, порты и токен бота.
2. Для рабочего Telegram положите конфиг WireGuard в `cert/TgWg.conf`. Без файла шлюз всё равно стартует, бот ходит напрямую.
3. Запустите:

```bash
docker compose up --build
```

Кабинет: [http://localhost:6070](http://localhost:6070)

Порты и секреты задаются в `.env`:

- `SIGNALB_PORT` — внешний порт кабинета
- `SIGNALB_DB_PASSWORD` — пароль PostgreSQL
- `SIGNALB_SESSION_SECRET` — подпись сессий
- `SIGNALB_SUPER_LOGIN` / `SIGNALB_SUPER_PASSWORD` — суперадмин
- `TELEGRAM_BOT_TOKEN` / `TELEGRAM_BOT_USERNAME` — бот
- `SIGNALB_PUBLIC_URL` — адрес кабинета в сообщениях бота

Суперадмин открывает `/super.html`, выпускает коды регистрации, правит и удаляет пользователей, организации и автомобили.

## Запуск без контейнера

Нужны JDK 17 и PostgreSQL. Создайте базу и пользователя:

```sql
CREATE USER signalb WITH PASSWORD 'signalb';
CREATE DATABASE signalb OWNER signalb;
```

При необходимости поправьте `src/main/resources/application.properties` или переменные окружения:

```bash
export SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:5432/signalb
export SPRING_DATASOURCE_USERNAME=signalb
export SPRING_DATASOURCE_PASSWORD=signalb
export SIGNALB_SUPER_LOGIN=super
export SIGNALB_SUPER_PASSWORD=signalb-super
export TELEGRAM_ENABLED=false
./gradlew bootRun
```

Локальный вход без бота: логин `local`, пароль из `SIGNALB_DEV_LOGIN_CODE` (по умолчанию `signalb-dev`). Либо код на странице входа.

## Регистрация

1. Пользователь пишет боту `/start` и получает одноразовый код регистрации.
2. На `/register.html` указывает имя, уникальный логин и пароль.
3. Повторный `/start` присылает код восстановления пароля для `/recover.html`.
4. Суперадмин тоже может выпустить код регистрации.

По логину администратора владелец добавляет его в организацию.

## Кабинет

1. Создайте организацию — вы становитесь владельцем.
2. Добавьте автомобиль: марка, госномер, `autoLogin`. В таблице виден числовой id для Android.
3. Откройте график, выберите показание и период.
4. Откройте карту: на ней видны все автомобили организации с последней GPS-позицией. Выберите машину и период, чтобы увидеть её маршрут.
5. Задайте порог алерта. Страница «Алерты» показывает машины, по которым порог превышался за период.

Владелец может добавить или удалить администратора и передать владение другому администратору.

## Android

Проект лежит рядом: `../SignalBAndroid`.

1. Соберите APK в Android Studio или `./gradlew assembleDebug`.
2. Администратор входит логином и паролем кабинета.
3. Указывает URL сервера, id автомобиля или `autoLogin`.
4. Ищет и подключает сканер OBD.
5. После сохранения снова доступна только форма входа. Пароль сам не подставляется.
6. Приложение в фоне собирает телеметрию, GPS и доступность адаптера. При потере связи с OBD даже на экране входа всплывает сообщение, и оно же появляется в уведомлении. Без сети точки хранятся локально.

Для эмулятора сервер на компьютере обычно доступен как `http://10.0.2.2:6070`.

## REST для телефона

- `POST /api/device/auth` — логин и пароль, в ответ токен
- `GET /api/device/vehicles/{id}` и `GET /api/device/vehicles/by-login/{autoLogin}`
- `POST /api/device/telemetry` — пачка точек, флаг `obdAvailable` и координаты `latitude` / `longitude`
- `POST /api/device/status` — доступность адаптера и текущие координаты

Заголовок: `Authorization: Bearer <token>`.
