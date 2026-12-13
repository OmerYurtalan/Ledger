# API Dokümantasyonu

Etkileşimli doküman: `GET /swagger-ui.html` · OpenAPI JSON: `GET /v3/api-docs`

- Taban yol: `/api/v1`
- Tarih/saat: ISO-8601 UTC, sonunda `Z` ile (`2026-11-01T00:00:00Z`). Aralıklar **[from, to)**: `from` dahil, `to` hariç.
- Para: ondalıklı sayı, pozitif olmalıdır.
- İstek gövdesinde tanımsız alan gönderilirse `400 MALFORMED_REQUEST` döner.
- Her yanıtta `X-Request-Id` başlığı bulunur. İstemci kendi değerini gönderebilir (en fazla 64 karakter, `A-Z a-z 0-9 . _ -`); aksi halde sunucu bir UUID üretir. Aynı değer hata gövdesinde `requestId` olarak döner ve o isteğin tüm log satırlarında yer alır.
- API yanıtları önbelleğe alınmaz (`Cache-Control: no-store`); ayrıca `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy: no-referrer` gönderilir.

## Kimlik doğrulama ve yetkilendirme

`/api/**` altındaki her istek `X-API-Key` başlığı taşımalıdır. Swagger UI, OpenAPI dokümanı, arayüz ve `/actuator/health` anahtarsız açıktır.

```http
X-API-Key: <anahtar>
```

| Anahtar | Yetki |
|---|---|
| Yönetici anahtarı (yapılandırmadan) | Tüm uçlar, tüm müşteri ve hesaplar |
| Müşteri anahtarı (`lk_...`) | Yalnızca kendi müşteri kaydı, kendi hesapları ve bu hesapları ilgilendiren işlemler |

| HTTP | `code` | Ne zaman |
|---|---|---|
| 401 | `UNAUTHORIZED` | Başlık yok, boş ya da anahtar geçersiz. Yanıtta `WWW-Authenticate: ApiKey` bulunur. |
| 403 | `FORBIDDEN` | Anahtar geçerli ama işlem yetkisi dışında: yönetici uçlarını müşteri çağırıyor ya da başka müşterinin hesabına erişiliyor. |
| 429 | `RATE_LIMITED` | Anahtar başına istek sınırı aşıldı (varsayılan: anlık 100, sonra saniyede 50). Yanıtta `Retry-After: 1` bulunur. |

**Oturum bilgisi:** `GET /me` anahtarın kime ait olduğunu döner: `{"role":"ADMIN","customerId":null}` ya da `{"role":"CUSTOMER","customerId":7}`. Arayüz bunu menüyü role göre göstermek için kullanır.

Aşağıdaki tablolardaki **Erişim** sütunu uç için gereken yetkiyi gösterir. "Sahip" yönetici ya da hesabın sahibi müşteri demektir.

## Müşteriler

| Metod | Yol | Erişim | Açıklama |
|---|---|---|---|
| POST | `/customers` | Yönetici | Müşteri oluştur. Gövde: `{"fullName","email"}` -> `201` |
| PUT | `/customers/{id}` | Yönetici veya müşterinin kendisi | Müşteri güncelle |
| GET | `/customers/{id}` | Yönetici veya müşterinin kendisi | Müşteri detayı |
| GET | `/customers?page=0&size=20&sort=id,asc` | Yönetici | Sayfalı liste. Sıralanabilir: `id, fullName, email, createdAt, updatedAt` |
| POST | `/customers/{id}/api-key` | Yönetici | Müşteri için API anahtarı üretir ya da yeniler -> `201` |

E-posta küçük harfe çevrilip kırpılır; aynı e-posta ikinci kez kullanılamaz (`409`).

**Müşteri anahtarı:** `POST /customers/{id}/api-key` yanıtı `{"customerId": 1, "apiKey": "lk_..."}` biçimindedir. Anahtar **yalnızca bu yanıtta bir kez** görünür; veritabanında yalnızca SHA-256 özeti saklanır, kaybedilen anahtar geri alınamaz. Aynı uca yeniden istek atmak yeni anahtar üretir ve eskisini geçersiz kılar.

## Hesaplar

| Metod | Yol | Erişim | Açıklama |
|---|---|---|---|
| POST | `/customers/{customerId}/accounts` | Yönetici veya müşterinin kendisi | Hesap aç. Gövde (isteğe bağlı): `{"currency":"TRY"}` (TRY, USD, EUR, GBP; varsayılan TRY) -> `201` |
| GET | `/customers/{customerId}/accounts` | Yönetici veya müşterinin kendisi | Müşterinin hesapları |
| GET | `/accounts/{accountId}` | Sahip | Hesap detayı ve bakiye |
| GET | `/accounts/{accountId}/balance` | Sahip | Güncel bakiye |
| PATCH | `/accounts/{accountId}/status` | Sahip | Aktif/pasif. Gövde: `{"active": false}` |

## Para hareketleri

Üç uç da isteğe bağlı `Idempotency-Key` başlığını (en fazla 64 karakter) kabul eder.

| Metod | Yol | Erişim | Gövde |
|---|---|---|---|
| POST | `/transactions/deposits` | Yüklenen hesabın sahibi | `{"accountId": 1, "amount": 100.00}` |
| POST | `/transactions/withdrawals` | Çekilen hesabın sahibi | `{"accountId": 1, "amount": 40.00}` |
| POST | `/transactions/transfers` | **Kaynak** hesabın sahibi | `{"sourceAccountId": 1, "targetAccountId": 2, "amount": 25.50}` |

Transferde hedef hesap başka bir müşteriye ait olabilir; yetki yalnızca para çıkan hesap için aranır.

Yanıt kodları: yeni işlem `201` (`Location` başlığıyla); aynı `Idempotency-Key` ile tekrar gelen aynı istek `200`, `Idempotent-Replayed: true` başlığı ve ilk işlemin sonucu.

Hesap satırı başka bir işlem tarafından uzun süre kilitli kalırsa (varsayılan `lock_timeout` 3 sn, 3 deneme) `409 ACCOUNT_BUSY` ve `Retry-After: 1` döner. Bu durumda hiçbir şey yazılmamıştır; istemci **aynı** `Idempotency-Key` ile güvenle tekrar deneyebilir.

```json
{
  "referenceNo": "5f1c0c1e-8a52-4b0e-9c47-2d7d3f6d1a10",
  "type": "TRANSFER",
  "status": "SUCCESS",
  "sourceAccountId": 1,
  "targetAccountId": 2,
  "amount": 25.5,
  "currency": "TRY",
  "initiatedBy": "customer:1",
  "createdAt": "2026-12-01T10:15:30.123Z"
}
```

## Toplu transfer

`POST /transactions/transfers/batch` — erişim: her kalemin **kaynak** hesabının sahibi (tek bir sorguyla kontrol edilir; biri bile yetkisizse hiçbir kalem çalışmaz, `403`).

```json
{
  "atomic": true,
  "transfers": [
    {"sourceAccountId": 1, "targetAccountId": 2, "amount": 100.00},
    {"sourceAccountId": 1, "targetAccountId": 3, "amount": 250.00}
  ]
}
```

| Mod | Davranış | Yanıt |
|---|---|---|
| `atomic: true` | Ya hepsi ya hiçbiri: tek veritabanı işlemi, tüm hesaplar bir kez ve artan id sırasıyla kilitlenir, satırlar JDBC batch ile yazılır. | `201` ve tüm kalemler. Bir kalem iş kuralını ihlal ederse hiçbir şey uygulanmaz: `422`, mesaj kalemi belirtir (`Item 2: Insufficient funds ...`). |
| `atomic: false` | Her kalem kendi işleminde çalışır; biri başarısız olsa da diğerleri devam eder. | `200`; `items[]` içinde her kalem için `succeeded`, `transaction` ya da `errorCode` + `message`. |

- En az 1, en fazla 100 kalem (`400 VALIDATION_ERROR`).
- `Idempotency-Key` gönderilirse (en fazla 60 karakter) kalem *i* `<anahtar>:<i>` ile saklanır. Aynı toplu istek tekrarlanırsa para ikinci kez hareket etmez, kayıtlı sonuç `replayed: true` ile döner.
- Yanıt özeti: `{atomic, replayed, total, succeeded, failed, items[]}`.

## İşlem geçmişi

**İşlem detayı:** `GET /transactions/{referenceNo}` — erişim: işlemin kaynak ya da hedef hesabının sahibi (yönetici her zaman). Bulunamazsa `404 TRANSACTION_NOT_FOUND`.

**Hesap geçmişi:** `GET /accounts/{accountId}/transactions` — erişim: hesabın sahibi (yönetici her zaman).

| Parametre | Açıklama |
|---|---|
| `from`, `to` | Tarih aralığı ([from, to)), tam ISO biçimi |
| `type` | `DEPOSIT`, `WITHDRAW`, `TRANSFER` |
| `status` | `PENDING`, `SUCCESS`, `FAILED` |
| `minAmount`, `maxAmount` | Tutar aralığı (dahil) |
| `page` (0), `size` (20, en fazla 100) | Sayfalama. `page × size` en fazla 10.000 olabilir; daha derini için tarih aralığını daraltın. |
| `sortBy` | `CREATED_AT` (varsayılan), `AMOUNT` |
| `direction` | `DESC` (varsayılan), `ASC` |

Her satırda hesap açısından `direction` (`IN`/`OUT`) ve `balanceAfter` (işlem sonrası bakiye) bulunur. Reddedilen işlemler `FAILED` durumu ve `failureReason` ile listelenir. Yanıt: `{content[], page, size, totalElements, totalPages}`.

## Raporlar

Yalnızca `SUCCESS` işlemler tutar toplamlarına girer.

| Yol | Erişim | Açıklama |
|---|---|---|
| `GET /reports/summary` | Yönetici | Toplam para girişi (yüklemeler), çıkışı (çekimler), net akış ve transfer hacmi |
| `GET /reports/periodic?period=DAILY\|WEEKLY\|MONTHLY` | Yönetici | Dönem bazında işlem sayısı (toplam/başarılı/başarısız) ve tutarlar |
| `GET /reports/accounts/{accountId}` | Sahip | Hesap bazlı hareket raporu: yükleme, çekim, gelen/giden transfer, net değişim |
| `GET /reports/status-stats` | Yönetici | Başarılı/başarısız sayıları ve oranı |

Ayrıntılı parametreler ve yanıt şemaları Swagger arayüzündedir.

## Hata yanıtı

```json
{
  "timestamp": "2026-12-01T10:15:30.123Z",
  "status": 422,
  "code": "INSUFFICIENT_FUNDS",
  "message": "Insufficient funds in account 1",
  "path": "/api/v1/transactions/withdrawals",
  "requestId": "0b6f4d0e-6a4f-4c43-9d0a-3f0f2a7e1c55"
}
```

| HTTP | `code` değerleri |
|---|---|
| 400 | `VALIDATION_ERROR` (`violations[]` alan bazlı), `MALFORMED_REQUEST`, `SAME_ACCOUNT_TRANSFER`, `INVALID_IDEMPOTENCY_KEY`, `INVALID_DATE_RANGE`, `INVALID_AMOUNT_RANGE`, `INVALID_PAGINATION`, `INVALID_CURRENCY` |
| 401 | `UNAUTHORIZED` (anahtar yok ya da geçersiz) |
| 403 | `FORBIDDEN` (anahtar geçerli, yetki yok) |
| 404 | `CUSTOMER_NOT_FOUND`, `ACCOUNT_NOT_FOUND`, `TRANSACTION_NOT_FOUND`, `REQUEST_ERROR` (bilinmeyen yol) |
| 409 | `EMAIL_ALREADY_EXISTS`, `IDEMPOTENCY_KEY_REUSED`, `DATA_CONFLICT`, `ACCOUNT_BUSY` (kilit beklemesi aşıldı, `Retry-After` ile), `CONCURRENT_MODIFICATION` (aynı kayıt eşzamanlı değişti) |
| 422 | `INSUFFICIENT_FUNDS`, `ACCOUNT_INACTIVE`, `CURRENCY_MISMATCH` |
| 429 | `RATE_LIMITED` (`Retry-After` ile) |
| 500 | `INTERNAL_ERROR` |

İş kuralı nedeniyle (422) reddedilen para hareketleri `FAILED` durumuyla işlem geçmişine yazılır.
