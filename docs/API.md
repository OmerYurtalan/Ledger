# API Dokümantasyonu

Etkileşimli doküman: `GET /swagger-ui.html` · OpenAPI JSON: `GET /v3/api-docs`

- Taban yol: `/api/v1`
- Tarih/saat: ISO-8601 UTC, sonunda `Z` ile (`2026-11-01T00:00:00Z`). Aralıklar **[from, to)**: `from` dahil, `to` hariç.
- Para: ondalıklı sayı, pozitif olmalıdır.
- İstek gövdesinde tanımsız alan gönderilirse `400 MALFORMED_REQUEST` döner.

## Müşteriler

| Metod | Yol | Açıklama |
|---|---|---|
| POST | `/customers` | Müşteri oluştur. Gövde: `{"fullName","email"}` -> `201` |
| PUT | `/customers/{id}` | Müşteri güncelle |
| GET | `/customers/{id}` | Müşteri detayı |
| GET | `/customers?page=0&size=20&sort=id,asc` | Sayfalı liste. Sıralanabilir: `id, fullName, email, createdAt, updatedAt` |

E-posta küçük harfe çevrilip kırpılır; aynı e-posta ikinci kez kullanılamaz (`409`).

## Hesaplar

| Metod | Yol | Açıklama |
|---|---|---|
| POST | `/customers/{customerId}/accounts` | Hesap aç. Gövde (isteğe bağlı): `{"currency":"TRY"}` (TRY, USD, EUR, GBP; varsayılan TRY) -> `201` |
| GET | `/customers/{customerId}/accounts` | Müşterinin hesapları |
| GET | `/accounts/{accountId}` | Hesap detayı ve bakiye |
| GET | `/accounts/{accountId}/balance` | Güncel bakiye |
| PATCH | `/accounts/{accountId}/status` | Aktif/pasif. Gövde: `{"active": false}` |

## Para hareketleri

Üç uç da isteğe bağlı `Idempotency-Key` başlığını (en fazla 64 karakter) kabul eder.

| Metod | Yol | Gövde |
|---|---|---|
| POST | `/transactions/deposits` | `{"accountId": 1, "amount": 100.00}` |
| POST | `/transactions/withdrawals` | `{"accountId": 1, "amount": 40.00}` |
| POST | `/transactions/transfers` | `{"sourceAccountId": 1, "targetAccountId": 2, "amount": 25.50}` |

Yanıt kodları: yeni işlem `201`; aynı `Idempotency-Key` ile tekrar gelen aynı istek `200` ve ilk işlemin sonucu.

```json
{
  "referenceNo": "5f1c0c1e-8a52-4b0e-9c47-2d7d3f6d1a10",
  "type": "TRANSFER",
  "status": "SUCCESS",
  "sourceAccountId": 1,
  "targetAccountId": 2,
  "amount": 25.5,
  "currency": "TRY",
  "createdAt": "2026-12-01T10:15:30.123Z"
}
```

## İşlem geçmişi

`GET /accounts/{accountId}/transactions`

| Parametre | Açıklama |
|---|---|
| `from`, `to` | Tarih aralığı ([from, to)), tam ISO biçimi |
| `type` | `DEPOSIT`, `WITHDRAW`, `TRANSFER` |
| `status` | `PENDING`, `SUCCESS`, `FAILED` |
| `minAmount`, `maxAmount` | Tutar aralığı (dahil) |
| `page` (0), `size` (20) | Sayfalama |
| `sortBy` | `CREATED_AT` (varsayılan), `AMOUNT` |
| `direction` | `DESC` (varsayılan), `ASC` |

Her satırda hesap açısından `direction` (`IN`/`OUT`) ve `balanceAfter` (işlem sonrası bakiye) bulunur. Reddedilen işlemler `FAILED` durumu ve `failureReason` ile listelenir. Yanıt: `{content[], page, size, totalElements, totalPages}`.

## Raporlar

Yalnızca `SUCCESS` işlemler tutar toplamlarına girer.

| Yol | Açıklama |
|---|---|
| `GET /reports/summary` | Toplam para girişi (yüklemeler), çıkışı (çekimler), net akış ve transfer hacmi |
| `GET /reports/periodic?period=DAILY\|WEEKLY\|MONTHLY` | Dönem bazında işlem sayısı (toplam/başarılı/başarısız) ve tutarlar |
| `GET /reports/accounts/{accountId}` | Hesap bazlı hareket raporu: yükleme, çekim, gelen/giden transfer, net değişim |
| `GET /reports/status-stats` | Başarılı/başarısız sayıları ve oranı |

Ayrıntılı parametreler ve yanıt şemaları Swagger arayüzündedir.

## Hata yanıtı

```json
{
  "timestamp": "2026-12-01T10:15:30.123Z",
  "status": 422,
  "code": "INSUFFICIENT_FUNDS",
  "message": "Insufficient funds in account 1",
  "path": "/api/v1/transactions/withdrawals",
  "violations": []
}
```

| HTTP | `code` değerleri |
|---|---|
| 400 | `VALIDATION_ERROR` (`violations[]` alan bazlı), `MALFORMED_REQUEST`, `SAME_ACCOUNT_TRANSFER`, `INVALID_IDEMPOTENCY_KEY` |
| 404 | `CUSTOMER_NOT_FOUND`, `ACCOUNT_NOT_FOUND`, `REQUEST_ERROR` (bilinmeyen yol) |
| 409 | `EMAIL_ALREADY_EXISTS`, `IDEMPOTENCY_KEY_REUSED`, `DATA_CONFLICT` |
| 422 | `INSUFFICIENT_FUNDS`, `ACCOUNT_INACTIVE`, `CURRENCY_MISMATCH` |
| 500 | `INTERNAL_ERROR` |

İş kuralı nedeniyle (422) reddedilen para hareketleri `FAILED` durumuyla işlem geçmişine yazılır.
