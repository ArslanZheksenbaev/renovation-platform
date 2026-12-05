# 🏗️ StroyCheck KZ — API Reference

**Базовый URL:** `http://localhost:8080`  
**Версия:** `1.0.0`

---

## � 1. Аутентификация (`/api/v1/auth`)

| Метод | Эндпоинт | Описание | Доступ |
|:---|:---|:---|:---|
| `POST` | `/register` | Регистрация нового пользователя | Публичный |
| `POST` | `/login` | Вход (email + пароль) | Публичный |
| `POST` | `/refresh` | Обновление Access Token через Refresh Token | Публичный |
| `POST` | `/logout` | Выход (отзывает все токены) | Bearer Token |
| `GET` | `/me` | Получить профиль текущего пользователя | Bearer Token |

---

## 👤 2. Профиль пользователя (`/api/v1/users`)

| Метод | Эндпоинт | Описание | Доступ |
|:---|:---|:---|:---|
| `GET` | `/me` | Получить свои данные (UserDto) | Bearer |
| `PUT` | `/me` | Обновить профиль (iin, fullName, city) | Bearer |
| `POST` | `/me/avatar` | Загрузить аватар (multipart/form-data) | Bearer |

---

## � 3. Заказы (`/api/v1/orders`)

| Метод | Эндпоинт | Описание | Доступ |
|:---|:---|:---|:---|
| `GET` | `/` | Список заказов (фильтры: role, status, page, size) | Bearer |
| `POST` | `/` | Создать новый заказ | Customer |
| `GET` | `/{id}` | Детальная информация о заказе | Bearer |
| `PUT` | `/{id}` | Обновить заказ (только статус DRAFT) | Customer |
| `DELETE` | `/{id}` | Удалить заказ (только статус DRAFT) | Customer |
| `POST` | `/{id}/assign-brigade` | Назначить бригаду (через brigadeUserId) | Customer |
| `POST` | `/{id}/accept` | Бригада принимает заказ: `{ "milestonesRevision": N }` — ревизия этапов, которую она видела. Этапы изменились → `409 ORDER_006` | Brigade |
| `POST` | `/{id}/reject` | Бригада отклоняет заказ | Brigade |
| `POST` | `/{id}/cancel` | Отменить заказ | Customer |
| `POST` | `/{id}/contract` | Загрузить PDF контракт | Customer |
| `POST` | `/{id}/parse-contract` | AI-парсинг PDF на этапы (milestones) | Customer |

---

## ⚖️ 3.1. Согласование разбивки по этапам (`/api/v1/orders`)

Пока заказ в `PENDING_BRIGADE`, бригада может принять разбивку заказчика, отказаться или предложить свои суммы и сроки для тех же этапов (общая сумма не меняется). Каждая замена этапов увеличивает `OrderDto.milestonesRevision` и делает старое предложение неактуальным (`SUPERSEDED`). Если заказчик принимает предложение, этапы получают новые суммы, а заказ сразу становится `ACTIVE`.

Доли этапов ограничены мягкими лимитами `stroycheck.milestones.split.*` (и при создании этапов, и в предложении): один этап ≤ 60 %, последний ≤ 40 % (от 3 этапов), каждый ≥ 3 %. Нарушение → `400 MILESTONE_007`. Заказ из одного этапа не проверяется.

| Метод | Эндпоинт | Описание | Доступ |
|:---|:---|:---|:---|
| `GET` | `/split-policy` | Текущие лимиты: `maxSharePercent`, `maxLastSharePercent`, `lastShareFromMilestones`, `minSharePercent` | Bearer |
| `GET` | `/{orderId}/split-proposals` | Предложения, новые сверху: `status` (`PENDING`, `ACCEPTED`, `REJECTED`, `WITHDRAWN`, `SUPERSEDED`), `items[]` (было → стало), `stale` | Стороны, Admin |
| `POST` | `/{orderId}/split-proposals` | `{ baseRevision, comment, items: [{ milestoneId, amount, dueDate? }] }` — все этапы ровно по разу, сумма = сумме заказа. Заменяет прежнее `PENDING`-предложение. Ошибки: `ORDER_006` (409), `ORDER_009`, `ORDER_010`, `ORDER_005`, `MILESTONE_007` | Brigade |
| `POST` | `/{orderId}/split-proposals/{id}/accept` | Принять: суммы и сроки этапов и оплат обновляются, заказ → `ACTIVE`. Уже рассмотрено → `409 ORDER_008` | Customer |
| `POST` | `/{orderId}/split-proposals/{id}/reject` | `{ "reason": "…" }` (необязательно), заказ остаётся `PENDING_BRIGADE` | Customer |

---

## � 4. Этапы работ (`/api/v1/orders/{orderId}/milestones`)

| Метод | Эндпоинт | Описание | Доступ |
|:---|:---|:---|:---|
| `GET` | `/` | Получить все этапы заказа | Bearer |
| `POST` | `/` | Создать/пересоздать этапы (списком) | Customer |
| `GET` | `/{id}` | Детали конкретного этапа | Bearer |
| `POST` | `/{id}/submit` | Сдать этап на проверку (нужен договор в `FULLY_SIGNED`, иначе `CONTRACT_012`) | Brigade |
| `POST` | `/{id}/confirm` | Подтвердить выполнение (приемка) | Customer |
| `POST` | `/{id}/dispute` | Открыть спор по этапу | Customer |
| `POST` | `/{id}/media` | Загрузить фотоотчет (multipart) | Brigade |

---

## 📄 4.1. Договор (`/api/v1/orders/{orderId}/contracts`), ТЗ-3

Стороны правят общий черновик, каждая правка создаёт новую ревизию и сбрасывает согласия. PDF формируется, когда обе стороны согласовали одну ревизию. До полной подписи любая сторона может вернуть договор на доработку.

| Метод | Эндпоинт | Описание | Доступ |
|:---|:---|:---|:---|
| `POST` | `/` | Создать договор (заказ в `ACTIVE`), поля заполняются из заказа и аккаунтов | Customer |
| `GET` | `/`, `/{id}` | Список / договор: `number`, `revision`, `customerApproved`, `brigadeApproved`, `pdfRevision`, `pdfSha256`, `signedPdfAvailable` | Стороны, Admin |
| `PATCH` | `/{id}` | Правка: `baseRevision` (обязательно), `comment`, свои реквизиты и общие условия. `null` — не менять, `""` — очистить. Устаревшая ревизия → `409 CONTRACT_008` | Стороны |
| `POST` | `/{id}/approve` | `{ "revision": N }` — согласовать версию, которую видел | Стороны |
| `POST` | `/{id}/reopen` | `{ "reason": "…" }` — вернуть на доработку, подписи сбрасываются | Стороны |
| `GET` | `/{id}/changes` | История: правки с diff, согласования, возвраты, подписи | Стороны, Admin |
| `POST` | `/{id}/sign/request` | SMS-код на телефон аккаунта | Стороны |
| `POST` | `/{id}/sign/verify` | `{ "smsCode": "123456" }`; код от старой ревизии → `409 CONTRACT_009` | Стороны |
| `GET` | `/{id}/pdf` | Ссылка на подписанную копию, иначе на PDF текущей ревизии | Стороны, Admin |

## 📁 4.2. Акты и пакет документов (`/api/v1/orders/{orderId}`), ТЗ-3

| Метод | Эндпоинт | Описание | Доступ |
|:---|:---|:---|:---|
| `GET` | `/documents/acts` | Акты принятых этапов: `number`, `acceptanceMethod` (`MANUAL` / `AUTO` / `DISPUTE`), `sha256`, `generatedAt` | Стороны, Admin |
| `GET` | `/documents/acts/{milestoneId}/pdf` | Ссылка на PDF акта; `202 DOCUMENT_002`, пока формируется; `DOCUMENT_001`, если этап не принят | Стороны, Admin |
| `GET` | `/documents.zip` | ZIP: `contract.pdf`, `acts/`, `receipts/`, `journal.pdf`, `photos/`, `manifest.txt` (SHA-256). Только при подписанном договоре, 5 скачиваний в час (`429 DOCUMENT_003`) | Стороны, Admin |

---

## 👷 5. Каталог бригад (`/api/v1/brigades`)

| Метод | Эндпоинт | Описание | Доступ |
|:---|:---|:---|:---|
| `GET` | `/` | Публичный каталог (фильтр по city) | Публичный |
| `GET` | `/{id}` | Публичный профиль бригады | Публичный |
| `PUT` | `/me` | Обновить описание, опыт, специализации | Brigade |
| `POST` | `/me/docs` | Загрузить документы на верификацию | Brigade |

---

## 💰 6. Инвойсы и Оплата (`/api/v1/invoices`)

| Метод | Эндпоинт | Описание | Доступ |
|:---|:---|:---|:---|
| `GET` | `/milestone/{milestoneId}` | Получить инвойс этапа | Bearer |
| `POST` | `/milestone/{milestoneId}` | Выставить Kaspi-инвойс на оплату | Brigade |

---

## ⚖️ 7. Споры и Модерация (`/api/v1/disputes`)

| Метод | Эндпоинт | Описание | Доступ |
|:---|:---|:---|:---|
| `GET` | `/` | Список своих споров | Bearer |
| `GET` | `/{id}` | Детали спора и чат | Bearer |
| `POST` | `/{id}/messages` | Отправить сообщение в чат спора | Частники |
| `POST` | `/{id}/resolve` | Закрыть спор с вердиктом | Admin |

---

## ⭐ 8. Отзывы (`/api/v1/reviews`)

| Метод | Эндпоинт | Описание | Доступ |
|:---|:---|:---|:---|
| `POST` | `/` | Оставить отзыв после завершения заказа | Bearer |
| `GET` | `/user/{userId}` | Получить отзывы пользователя/бригады | Публичный |

---

## ⚙️ 9. Админ-панель (`/api/v1/admin`)

| Метод | Эндпоинт | Описание | Доступ |
|:---|:---|:---|:---|
| `GET` | `/brigades/pending` | Список бригад, ожидающих верификации | Admin |
| `POST` | `/brigades/{id}/verify` | Одобрить профиль бригады | Admin |

---

## 🔗 10. Вебхуки (`/api/v1/webhooks`)

| Метод | Эндпоинт | Описание | Доступ |
|:---|:---|:---|:---|
| `POST` | `/kaspi/payment-success` | Коллбэк от Kaspi об успешной оплате | Каспи (IP) |

---

## 📦 Основные модели данных (DTO)

Здесь описаны структуры объектов, которые API принимает в `RequestBody` и возвращает в поле `data`.

### 🔐 Auth & User
#### `UserDto` / `UserProfile`
| Поле | Тип | Описание |
|:---|:---|:---|
| `id` | UUID | Уникальный ID пользователя |
| `email` | String | Электронная почта |
| `phone` | String | Номер телефона (12 цифр) |
| `fullName` | String | Полное имя |
| `role` | Enum | `CUSTOMER`, `BRIGADE`, `ADMIN` |
| `city` | String | Город проживания |
| `avatarUrl` | String | Ссылка на аватар (если есть) |

#### `AuthResponse`
```json
{
  "accessToken": "string",
  "refreshToken": "string",
  "user": { "$ref": "UserProfile" }
}
```

---

### 📝 Orders
#### `OrderDto` (Детальный)
| Поле | Тип | Описание |
|:---|:---|:---|
| `id` | UUID | ID заказа |
| `customerId` | UUID | ID заказчика |
| `customerName` | String | Имя заказчика |
| `brigadeId` | UUID | ID выбранной бригады (опц.) |
| `brigadeName` | String | Имя бригады (опц.) |
| `title` | String | Заголовок заказа |
| `description` | String | Подробное описание |
| `address` | String | Адрес объекта |
| `city` | String | Город |
| `totalAmount` | Long | Общая сумма заказа (в тиынах/тенге) |
| `escrowAmount` | Long | Сумма в эскроу (уже оплаченная) |
| `status` | Enum | `DRAFT`, `PENDING_BRIGADE`, `ACTIVE`, `IN_PROGRESS`, `DISPUTED`, `COMPLETED`, `CANCELLED` |
| `milestones` | Array | Список `MilestoneDto` |

#### `OrderListDto` (Для списков)
Упрощенная версия: `id`, `title`, `city`, `totalAmount`, `status`, `customerName`, `brigadeName`, `createdAt`.

---

### 🏁 Milestones & Media
#### `MilestoneDto`
| Поле | Тип | Описание |
|:---|:---|:---|
| `id` | UUID | ID этапа |
| `title` | String | Название этапа |
| `amount` | Long | Сумма к оплате за этап |
| `status` | Enum | `PENDING`, `SUBMITTED` (на проверке), `CONFIRMED` (принят), `DISPUTED` (спор), `REJECTED` |
| `sortOrder` | Integer | Порядок отображения (0, 1, 2...) |
| `media` | Array | Список `MilestoneMediaDto` (фотоотчеты) |

#### `MilestoneMediaDto`
| Поле | Тип | Описание |
|:---|:---|:---|
| `id` | UUID | ID медиа-файла |
| `fileUrl` | String | Прямая ссылка на файл (S3/Minio) |
| `mediaType` | Enum | `PHOTO`, `VIDEO`, `DOCUMENT` |

---

### 👷 Brigades
#### `BrigadeDto`
| Поле | Тип | Описание |
|:---|:---|:---|
| `description` | String | Описание бригады (о себе) |
| `experienceYears`| Int | Опыт работы в годах |
| `rating` | Double | Средний рейтинг (0.0 - 5.0) |
| `isVerified` | Boolean | Пройдена ли проверка документов |
| `specializations`| Array | `GENERAL`, `ELECTRICAL`, `PLUMBING`, `TILING`, `PAINTING`, `ROOFING`, `FOUNDATION`, `FINISHING` |
| `portfolioUrls` | Array | Ссылки на фото работ |

---

### ⚖️ Disputes
#### `DisputeDto`
| Поле | Тип | Описание |
|:---|:---|:---|
| `id` | UUID | ID спора |
| `milestoneId` | UUID | По какому этапу открыт спор |
| `status` | Enum | `OPEN`, `NEGOTIATING`, `MODERATING`, `RESOLVED`, `CLOSED` |
| `description` | String | Суть претензии |
| `messages` | Array | История чата (`DisputeMessageDto`) |

---

### 💰 Invoices
#### `InvoiceDto`
| Поле | Тип | Описание |
|:---|:---|:---|
| `id` | UUID | Внутренний ID |
| `kaspiInvoiceId` | String | ID счета в системе Kaspi |
| `amount` | Long | Сумма счета |
| `status` | Enum | `PENDING`, `PAID`, `EXPIRED`, `CANCELLED` |
