# Verimenta — размещение MVP через JAR и Docker Compose

Схема запуска: **собрать JAR на компьютере → передать JAR на сервер → собрать
небольшой Docker-образ → запустить приложение и PostgreSQL одной командой**.
Исходный код, Java и Maven на сервер устанавливать не требуется. Фронтенд уже
включён в JAR и обслуживается Spring Boot.

Инструкция рассчитана на новый Linux VPS с Ubuntu 24.04 и SSH. Ниже выбран Oracle
Cloud Always Free; те же файлы работают на другом VPS с Docker. На сервере
приложение и база работают в отдельных контейнерах. Для публичного сайта
добавляется Caddy, который обслуживает HTTPS.

## 1. Бесплатные варианты

Условия проверены **3 декабря 2026 года**. Перед созданием ресурсов проверьте
действующий тариф и доступность регистрации для своей страны и карты.

| Вариант | Что бесплатно и какие ограничения | Подходит для этой схемы |
| --- | --- | --- |
| [Oracle Cloud Always Free](https://docs.oracle.com/en-us/iaas/Content/FreeTier/freetier_topic-Always_Free_Resources.htm) | В актуальной документации A1: суммарно до 2 OCPU и 12 ГБ RAM, 200 ГБ блочного хранилища в рамках квот. Нужна доступная Always Free VM в домашнем регионе. Малоиспользуемые VM могут быть отозваны. | Да: полноценная VM позволяет запускать Docker Compose и свою PostgreSQL с pgvector. Основной вариант этой инструкции. |
| [Render Free](https://render.com/docs/free) | Бесплатный веб-сервис засыпает после 15 минут без запросов. Бесплатная PostgreSQL: 1 ГБ, срок 30 дней, затем нужна оплата для продолжения. | Для короткой демонстрации. Это размещение отдельных сервисов платформы; приведённая инструкция для VPS напрямую к нему не применяется. |
| [Railway Free](https://railway.com/pricing) | Бесплатные кредиты в пределах тарифа; до 0,5 ГБ RAM на сервис и 0,5 ГБ диска. Не означает бесплатную непрерывную работу приложения и БД без ограничений. | Есть [импорт сервисов из Compose](https://docs.railway.com/builds/dockerfiles), но потребуется адаптация к сети, переменным и хранилищу Railway. |
| [Koyeb Free](https://www.koyeb.com/docs/reference/instances) | Бесплатный веб-сервис: 512 МБ RAM и 0,1 vCPU, засыпает после часа простоя. [Бесплатная БД](https://www.koyeb.com/docs/databases) ограничена 5 часами вычислений в месяц и 1 ГБ хранения. | Для пробы платформы; не выбираю для постоянного Java MVP с собственной PostgreSQL. |

**Выбор для этого проекта — Oracle A1, если удаётся получить бесплатную VM.**
Это рекомендация по совместимости: готовый Compose можно выполнить на сервере
без преобразования в сервисы платформы. Лимит A1 в текущей документации —
2 OCPU / 12 ГБ, а не 4 / 24 из старых инструкций. Выделяйте ресурсы только в
рамках свободной квоты своего аккаунта; остальные VM и диски тоже её расходуют.

[Регистрация Oracle](https://www.oracle.com/cloud/free/faq/) требует проверку
платёжной карты; доступность зависит от страны. Ошибка `out of host capacity`
означает нехватку подходящих машин в регионе, а не ошибку Compose. В этом случае
выберите другой availability domain в домашнем регионе или попробуйте позже.
Не рассчитывайте на trial-кредиты как на бессрочный бесплатный тариф. Бэкапы
нужны и для бесплатного MVP: провайдер может отозвать малоиспользуемую VM.

## 2. Какие файлы подготовлены

В репозитории уже есть:

```text
deploy/
  Dockerfile             # только запуск заранее собранного JAR
  docker-compose.yml     # Java-приложение и PostgreSQL 18 с pgvector
  compose.https.yml      # Caddy для публичного HTTPS
  Caddyfile              # настройки прокси
  .env.example           # шаблон настроек
  .dockerignore          # в Docker build передаётся только app.jar
  .gitignore             # секреты, JAR и дампы не коммитятся
  README.md              # эта инструкция
```

После сборки появится `deploy/app.jar`. Его не нужно коммитить в Git.
Корневой `docker-compose.yml` оставлен для прежнего запуска базы из IDE.
Команды этой инструкции используют **Compose из папки deploy**, на сервере
она будет называться `/opt/verimenta`.

## 3. Собрать JAR на своём компьютере

Откройте терминал **в корне проекта**, где находятся `pom.xml` и `mvnw`.
Проект настроен на Java 25. Используйте JDK 25, например
[Eclipse Temurin](https://adoptium.net/installation/), либо вариант сборки через
Docker ниже. JRE без компилятора для сборки не подходит.

### macOS или Linux с установленной JDK 25

```sh
java -version
sh ./mvnw --batch-mode -DskipTests clean package
cp target/cognexa-0.0.1-SNAPSHOT.jar deploy/app.jar
```

### Windows PowerShell с установленной JDK 25

```powershell
java -version
.\mvnw.cmd --batch-mode -DskipTests clean package
Copy-Item target\cognexa-0.0.1-SNAPSHOT.jar deploy\app.jar
```

### Если JDK 25 нет, но уже установлен Docker

На macOS/Linux можно собрать JAR в отдельном контейнере Java 25. В таком
случае локальная версия Java не имеет значения:

```sh
docker run --rm \
  -v "$PWD:/workspace" \
  -v verimenta-maven-cache:/root/.m2 \
  -w /workspace eclipse-temurin:25-jdk-noble \
  sh ./mvnw --batch-mode -DskipTests clean package
cp target/cognexa-0.0.1-SNAPSHOT.jar deploy/app.jar
```

Дождитесь `BUILD SUCCESS`. Результат — исполняемый Spring Boot JAR
`target/cognexa-0.0.1-SNAPSHOT.jar`; копия для загрузки — `deploy/app.jar`.
Файл `.jar.original`, если он появился, для запуска не используйте.
`-DskipTests` отключает выполнение тестов при упаковке; это не проверка приложения.
Не меняйте Java 25 на Java 21 в Dockerfile: JAR собран для Java 25.

`deploy/Dockerfile` использует готовую JRE 25, копирует `app.jar` и выполняет
`java -jar /app/app.jar` от непривилегированного пользователя. Maven в этом
образе отсутствует. JAR можно собрать на компьютере другой архитектуры:
сам Docker-образ будет собран под архитектуру VPS уже на сервере.

## 4. Создать бесплатный сервер Oracle

1. Зарегистрируйтесь в [Oracle Cloud](https://www.oracle.com/cloud/free/).
   Выберите домашний регион, в котором доступны бесплатные ресурсы.
2. Создайте VCN через мастер **Create VCN with Internet Connectivity**:
   нужна публичная подсеть и маршрут через Internet Gateway.
3. Откройте **Compute → Instances → Create instance**.
4. Выберите Ubuntu 24.04 и совместимый ARM-образ, форму **VM.Standard.A1.Flex**.
   Для одной VM можно выбрать 2 OCPU и 12 ГБ RAM, если вся эта бесплатная квота
   свободна. Диск около 50 ГБ помещается в общий лимит 200 ГБ при отсутствии
   других дисков. Проверяйте квоты и отметки бесплатности в своей консоли.
5. Укажите публичную подсеть и назначение публичного IPv4. Создайте или загрузите
   SSH-ключ; сохраните закрытый ключ на компьютере.
6. В security list или NSG добавьте входящие **TCP 80 и TCP 443**, источник
   `0.0.0.0/0`. Для SSH оставьте TCP 22 с вашего IP. UDP 443 необязателен,
   он нужен только для HTTP/3. Порты базы 5432/5433 и приложения 8080 наружу
   не открывайте.
7. Запишите Public IP. В следующих командах заменяйте `SERVER_IP` своим адресом.

[Официальная инструкция создания VM](https://docs.oracle.com/en-us/iaas/Content/Compute/Tasks/launchinginstance.htm).
Если у вас другая Ubuntu VPS, переходите к следующему шагу.

## 5. Подключиться к VPS и установить Docker

С компьютера подключитесь к серверу. Для Ubuntu-образа Oracle стандартный
пользователь — `ubuntu`. Вместо пути к ключу укажите свой файл:

```sh
chmod 600 ~/.ssh/your-oracle-key
ssh -i ~/.ssh/your-oracle-key ubuntu@SERVER_IP
```

Следующие команды выполняйте **в SSH на сервере**, а не на компьютере.
Они рассчитаны на чистую Ubuntu 24.04 и устанавливают Docker из
[официального репозитория](https://docs.docker.com/engine/install/ubuntu/):

```sh
sudo apt-get update
sudo apt-get install -y ca-certificates curl openssl
sudo install -m 0755 -d /etc/apt/keyrings
sudo curl -fsSL https://download.docker.com/linux/ubuntu/gpg \
  -o /etc/apt/keyrings/docker.asc
sudo chmod a+r /etc/apt/keyrings/docker.asc
sudo tee /etc/apt/sources.list.d/docker.sources > /dev/null <<EOF_DOCKER
Types: deb
URIs: https://download.docker.com/linux/ubuntu
Suites: $(. /etc/os-release && echo "$VERSION_CODENAME")
Components: stable
Architectures: $(dpkg --print-architecture)
Signed-By: /etc/apt/keyrings/docker.asc
EOF_DOCKER
sudo apt-get update
sudo apt-get install -y docker-ce docker-ce-cli containerd.io \
  docker-buildx-plugin docker-compose-plugin
sudo systemctl enable --now docker
sudo docker run --rm hello-world
sudo docker compose version
sudo mkdir -p /opt/verimenta
sudo chown "$USER":"$(id -gn)" /opt/verimenta
```

Дальше используется `sudo docker compose`, чтобы не добавлять пользователя
в группу Docker. Java, Maven, Node.js и PostgreSQL на хост отдельно не ставьте.

## 6. Передать JAR и файлы запуска

Откройте **второе окно терминала на компьютере**, перейдите в корень проекта
и выполните. В Windows терминал с OpenSSH также поддерживает `scp`:

```sh
scp -i ~/.ssh/your-oracle-key \
  deploy/app.jar deploy/Dockerfile deploy/.dockerignore \
  deploy/docker-compose.yml deploy/compose.https.yml \
  deploy/Caddyfile deploy/.env.example \
  ubuntu@SERVER_IP:/opt/verimenta/
```

Команда написана для macOS/Linux. В PowerShell перечислите те же файлы в одну
строку, используйте пути `deploy\app.jar` и путь к своему ключу.
Передавайте именно перечисленные файлы: локальный `.env` с реквизитами
разработки не нужен. Папку `data18` на сервер копировать не требуется.

На **сервере** проверьте файлы:

```sh
cd /opt/verimenta
ls -lah
```

Рядом должны лежать `app.jar`, `Dockerfile`, оба Compose-файла и `Caddyfile`.
Если JAR лежит под исходным именем, переименуйте его в `app.jar`.

## 7. Настроить пароль базы и JWT

На **новом сервере**, где ещё нет своего `.env`:

```sh
cd /opt/verimenta
cp .env.example .env
chmod 600 .env
openssl rand -hex 32
openssl rand -base64 32
nano .env
```

Первый случайный результат вставьте в `DB_PASSWORD`, второй — в
`AUTH_JWT_SECRET`. Не используйте один ключ вместо другого. Оставьте:

```dotenv
DB_USER=cognexa
AUTH_COOKIE_SECURE=true
EMBEDDING_ENABLED=false
GENERATION_PROVIDER=stub
```

`AUTH_JWT_SECRET` — Base64-строка не менее чем из 32 случайных байт.
`DB_PASSWORD` удобно хранить в hex: не возникает проблем с интерполяцией `$`.
Секреты не коммитьте и не показывайте в журнале команд. Значения задавайте без
кавычек. Не выполняйте `source .env`: это файл настроек, а не shell-скрипт.
При повторном развёртывании существующий `.env` не перезаписывайте шаблоном.

Без ключей Cloudflare работают аккаунты, сообщества и сообщения.
**Новые загрузки документов и поиск по смыслу в этом режиме отключены.**
Для этих функций задайте реальные `ACCOUNT_ID`, `API_TOKEN` с доступом
к Workers AI и включите `EMBEDDING_ENABLED=true`. Фиктивные значения из
корневого `.env.example` для сервера не используйте.
Генерация ответов настраивается отдельно через `GENERATION_*`; `stub`
не генерирует ответ. Квоты и возможная стоимость внешних ИИ API не входят
в бесплатность хостинга.

## 8. Получить бесплатный адрес и HTTPS

Можно использовать свой домен. Если домена нет, [DuckDNS](https://www.duckdns.org/)
бесплатно предоставляет поддомены `*.duckdns.org`, указывающие на ваш IP.

1. Войдите на DuckDNS, создайте свободное имя, например `my-verimenta`.
2. Укажите Public IPv4 вашего VPS и сохраните запись. Получится адрес
   `my-verimenta.duckdns.org`; примерное имя может быть уже занято — выберите своё.
3. На сервере в `.env` установите `DOMAIN` без протокола и пути:

```dotenv
DOMAIN=my-verimenta.duckdns.org
```

4. Проверьте DNS с компьютера:

```sh
nslookup my-verimenta.duckdns.org
```

Ответ должен содержать IP сервера. При изменении IP обновите запись DuckDNS.
Для своего домена создайте A-запись на этот IP; AAAA добавляйте только с рабочим
IPv6. Убедитесь, что 80/443 доступны в NSG/security list и сетевом экране ОС,
а другой веб-сервер не занимает эти порты.

[Caddy получает и продлевает HTTPS-сертификат](https://caddyserver.com/docs/automatic-https)
для настроенного домена. Передавать API-токен DuckDNS в Caddy не требуется:
используется обычная проверка домена через открытые порты, а не DNS challenge.

## 9. Запустить приложение и базу

На **сервере**:

```sh
cd /opt/verimenta
sudo docker compose -f docker-compose.yml -f compose.https.yml config --quiet
sudo docker compose -f docker-compose.yml -f compose.https.yml \
  up -d --build --wait --wait-timeout 300
sudo docker compose -f docker-compose.yml -f compose.https.yml ps
```

Compose сначала запускает PostgreSQL и ждёт его готовности, затем запускает
приложение. Flyway автоматически применяет миграции, включая создание расширения
`vector`. Нужен именно образ **pgvector/pgvector**, а не обычный `postgres`.
Затем стартует Caddy. Состояние Caddy `running` ещё не доказывает выпуск
сертификата — проверьте сайт и журнал.

Проверка на сервере:

```sh
curl -i http://127.0.0.1:8080/
curl -i https://my-verimenta.duckdns.org/
sudo docker compose logs --tail=100 app
sudo docker compose -f docker-compose.yml -f compose.https.yml logs --tail=100 caddy
```

Ожидается `HTTP 200` и HTML Verimenta. Для проверки используется GET (`curl -i`),
поскольку HEAD-запрос (`curl -I`) может быть закрыт правилами авторизации проекта.
Не обходите ошибки сертификата через `curl -k` при итоговой проверке.

Откройте `https://my-verimenta.duckdns.org` в браузере, зарегистрируйтесь,
создайте сообщество и канал, отправьте сообщение. Обновите страницу и проверьте,
что оно сохранилось. Незалогиненный запрос `/api/auth/me` должен получать 401.

В контейнере строка подключения — `jdbc:postgresql://postgres:5432/cognexa`.
`postgres` здесь — имя сервиса Docker. `localhost` указывал бы на контейнер
приложения, а не на базу. DB_URL из локального `.env` не передаётся в этот стек.

## 10. Локальная проверка без домена

Этот шаг необязателен и выполняется **на компьютере из папки deploy**.
Создайте отдельный `.env` из `deploy/.env.example`, заполните пароль и JWT,
установите `AUTH_COOKIE_SECURE=false` и выполните:

```sh
docker compose up -d --build --wait --wait-timeout 300
```

Откройте `http://localhost:8080`. Без HTTPS-файла работают только app и postgres;
`DOMAIN` не требуется. На сервере такой HTTP-режим можно проверить через SSH-туннель:

```sh
ssh -i ~/.ssh/your-oracle-key -L 8080:127.0.0.1:8080 ubuntu@SERVER_IP
```

Браузер тогда тоже открывает `http://localhost:8080`. Для публичного сайта
используйте шаги 8–9 и `AUTH_COOKIE_SECURE=true`; пароль не следует передавать
через открытый HTTP. Приложение по умолчанию не публикуется на внешнем 8080.

## 11. Где данные и как сделать копию

PostgreSQL хранится в именованном томе `postgres_data` этого Compose-проекта.
Пересоздание контейнера app и обычный `docker compose down` не удаляют том.
`down -v` удаляет тома: для обычного перезапуска его не используйте.
Название папки/Compose-проекта сохраняйте при обновлениях, иначе Compose может
подключить другой, пустой том. Старая локальная база `data18` автоматически
в новую базу не переносится; для переноса нужен `pg_dump` и `pg_restore`.

На сервере сделайте дамп, включающий аккаунты, сообщения и загруженные файлы
(их байты хранятся в PostgreSQL):

```sh
cd /opt/verimenta
umask 077
mkdir -p backups
sudo docker compose exec -T postgres sh -c \
  'pg_dump -U "$POSTGRES_USER" -d "$POSTGRES_DB" -Fc --no-owner --no-acl' \
  > backups/verimenta.dump.partial && mv backups/verimenta.dump.partial backups/verimenta.dump
sudo docker compose exec -T postgres pg_restore --list < backups/verimenta.dump
```

При ошибке `pg_dump` остаётся `.partial`, не выдавайте его за полноценную копию.
Имя в примере фиксированное: сохраняйте отдельные версии копий с датой.
Скачайте копию **с компьютера**, а не из SSH:

```sh
scp -i ~/.ssh/your-oracle-key \
  ubuntu@SERVER_IP:/opt/verimenta/backups/verimenta.dump ./
```

Храните дамп и защищённую копию `.env` вне VPS. Периодически проверяйте
восстановление на отдельной базе. Проверка оглавления не заменяет такое
восстановление. Смена `DB_PASSWORD` в `.env` не меняет пароль роли в уже
созданной PostgreSQL — не удаляйте том ради исправления реквизитов.

## 12. Как обновлять MVP

1. Сделайте дамп и сохраните предыдущий JAR вне Docker build-контекста.
2. На компьютере снова соберите JAR командами шага 3.
3. Передайте его с компьютера сначала под временным именем:

```sh
scp -i ~/.ssh/your-oracle-key deploy/app.jar \
  ubuntu@SERVER_IP:/opt/verimenta/app.jar.next
```

4. На сервере замените JAR и пересоберите только образ приложения:

```sh
cd /opt/verimenta
cp app.jar app.jar.previous
mv app.jar.next app.jar
sudo docker compose build app
sudo docker compose -f docker-compose.yml -f compose.https.yml \
  up -d --wait --wait-timeout 300
```

База сохраняется в томе. Выполните проверку входа и сообщений после обновления.
Миграции Flyway могут изменить схему; старый JAR после них не всегда совместим.
Для отката используйте совместимый код либо восстанавливайте дамп вместе с
соответствующей версией приложения.

Если меняли только `.env`, выполните `sudo docker compose up -d app`:
контейнер получит новое окружение. Обычный `restart` его не перечитывает.
При изменении домена используйте оба Compose-файла, чтобы пересоздать Caddy.

## 13. Если не запустилось

| Симптом | Что проверить |
| --- | --- |
| `COPY app.jar` не находит файл | Рядом с deploy/Dockerfile должен лежать готовый `app.jar`. Сначала шаг 3. |
| `UnsupportedClassVersionError` | JAR собран для более новой Java. Для проекта используйте Java 25 в сборке и JRE 25 в образе. |
| app перезапускается | `sudo docker compose logs --tail=200 app`; Base64 JWT, пароль базы, память, настройки Cloudflare. |
| Ошибка пароля PostgreSQL | Сверьте `.env` с реквизитами, с которыми впервые создали том; изменение env не меняет роли базы. |
| Не открывается сайт | DNS, публичный IP, маршрут через Internet Gateway, security list/NSG, firewall ОС, занятые 80/443, логи Caddy. |
| HTTPS есть, но вход не сохраняется | Открывайте именно HTTPS-домен; проверьте cookies. Сеанс в проекте длится 15 минут, затем нужен повторный вход. |
| Не загружаются документы/не работает поиск | Нужны `EMBEDDING_ENABLED=true` и действующие ключи Cloudflare. |
| Приложение завершается с OOM / кодом 137 | Проверьте `sudo docker stats --no-stream`, лимит APP_MEMORY_LIMIT и свободную RAM. |
| На сервере появилась пустая база | Проверьте, что используете прежний Compose-проект и том, а не другую папку/имя проекта. |

Для остановки и повторного запуска всего стека:

```sh
sudo docker compose -f docker-compose.yml -f compose.https.yml stop
sudo docker compose -f docker-compose.yml -f compose.https.yml up -d
```
