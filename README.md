# Ledger – Finansal İşlem ve Para Transferi Sistemi

Müşterilerin hesaplarında bakiye tuttuğu; para yükleme, çekme ve hesaplar arası transfer yapabildiği; tüm hareketlerin silinemez biçimde kaydedildiği, eşzamanlı kullanıma dayanıklı bir backend servisi.

[![CI](https://github.com/OmerYurtalan/yui-odev-omer-hn8c8f/actions/workflows/ci.yml/badge.svg)](https://github.com/OmerYurtalan/yui-odev-omer-hn8c8f/actions/workflows/ci.yml)

**Teknoloji:** Java 21, Spring Boot 3.5, Spring Data JPA (Hibernate) + JDBC, PostgreSQL 16, Flyway, springdoc-openapi, JUnit 5, Mockito, Testcontainers, ArchUnit, JaCoCo, GitHub Actions.

## Öne çıkanlar

| Konu | Ne yapıldı |
|---|---|
| Eşzamanlılık | Satır kilitleri her zaman artan id sırasıyla (deadlock yok), `lock_timeout` + sınırlı yeniden deneme, kilit çakışmasında `409 ACCOUNT_BUSY` |
| Veri tutarlılığı | `NUMERIC(19,4)` / `BigDecimal`, `CHECK (balance >= 0)`, silinemez işlem tablosu (trigger), idempotency (`UNIQUE` ile yarış güvenli) |
| SQL | `EXPLAIN ANALYZE` ile ölçülen indeksler (covering / partial), hesap geçmişi için `UNION ALL` sorgusu: 1M satırda 417 ms → 0,2 ms |
| Toplu işlem | 100 kalemlik toplu transfer: atomik (tek transaction, JDBC batch) ya da kalem bazlı |
| Güvenlik | Yönetici / müşteri API anahtarları (yalnızca SHA-256 özeti saklanır), sahiplik kontrolleri, anahtar başına hız sınırı, güvenlik başlıkları, üretimde zayıf yönetici anahtarıyla açılmama, her işlemde işlemi başlatanın kaydı |
| İzlenebilirlik | Her istekte `X-Request-Id`; her log satırında istek kimliği ve çağıran; hata gövdesinde `requestId` |
| Test | 65 birim + 39 entegrasyon testi (gerçek PostgreSQL), ArchUnit katman kuralları, JaCoCo eşiği (satır ≥ %85, dal ≥ %70), yük testi |
| Arayüz | Rol bazlı web paneli: genel bakış ve grafikler, hesaplar, para hareketleri, toplu transfer, filtreli geçmiş + CSV, raporlar |

## Hızlı başlangıç (Docker Compose)

Gereksinim: Docker Desktop (çalışır durumda).

```bash
docker compose up --build
```

İlk çalıştırmada Maven bağımlılıkları indirildiği için birkaç dakika sürebilir.

- **Web arayüzü: http://localhost:8080** (yönetici anahtarı `dev-secret-key` ile giriş)
- API: http://localhost:8080/api/v1
- Swagger UI (endpoint dokümantasyonu): http://localhost:8080/swagger-ui.html
- Sağlık kontrolü: http://localhost:8080/actuator/health

Durdurmak için `Ctrl+C`, ardından `docker compose down`. Veritabanı verisi `pgdata` hacminde saklanır; sıfırdan başlamak için `docker compose down -v`.

## Kimlik doğrulama (API Key)

`/api/**` altındaki her istek `X-API-Key` başlığı ister. İki tür anahtar vardır:

| Anahtar | Nereden gelir | Yetkisi |
|---|---|---|
| Yönetici anahtarı | Yapılandırmadan (`API_KEY`) | Her şey: müşteri oluşturma ve listeleme, müşteri anahtarı üretme, genel raporlar, tüm hesaplar |
| Müşteri anahtarı | Yönetici üretir | Yalnızca kendi müşteri kaydı, kendi hesapları ve bu hesapların işlemleri |

Başlık yoksa ya da anahtar geçersizse `401`, anahtar geçerli ama işlem yetkisi dışındaysa (örneğin başkasının hesabı) `403` döner. Swagger UI, OpenAPI dokümanı, arayüz (`/`) ve `/actuator/health` anahtarsız açıktır. Ayrıntı için [docs/API.md](docs/API.md).

### Yönetici anahtarı

Yerel geliştirmede varsayılan yönetici anahtarı:

```text
dev-secret-key
```

Değer `application.yml` içindeki şu ayardan gelir:

```yaml
app:
  security:
    api-key: ${API_KEY:dev-secret-key}
```

`API_KEY` ortam değişkeni tanımlıysa o kullanılır, değilse `dev-secret-key`.

**Docker Compose** yönetici anahtarı olarak varsayılan `dev-secret-key`'i kullanır. Değiştirmek için: `API_KEY=guclu-bir-anahtar docker compose up --build`.

Üretimde varsayılan anahtar kullanılmamalı; güçlü ve gizli bir anahtar tanımlanmalıdır. Bu kod tarafından da zorlanır: uygulama `prod` profiliyle (`SPRING_PROFILES_ACTIVE=prod`) çalışırken anahtar varsayılan değerse ya da 32 karakterden kısaysa **hiç açılmaz**. Diğer ortamlarda varsayılan anahtar yalnızca log'da uyarı üretir. Gerçek anahtarları GitHub gibi ortamlarda paylaşmayın.

### Müşteri anahtarı nasıl alınır

Müşteri anahtarını yalnızca yönetici üretir:

1. Yönetici anahtarıyla müşteri oluşturulur (`POST /api/v1/customers`).
2. Yönetici anahtarıyla `POST /api/v1/customers/{id}/api-key` çağrılır. Yanıt `201`:

```json
{ "customerId": 1, "apiKey": "lk_Zk3..." }
```

**Anahtar yalnızca bu yanıtta bir kez gösterilir.** Veritabanında anahtarın kendisi değil, yalnızca SHA-256 özeti saklanır (`customers.api_key_hash`); bu yüzden kaybedilen anahtar geri alınamaz. Aynı uca tekrar istek atmak yeni bir anahtar üretir ve eskisini geçersiz kılar.

## Örnek akış

```bash
# 1) Yönetici: müşteri oluştur
curl -X POST http://localhost:8080/api/v1/customers \
  -H 'Content-Type: application/json' \
  -H 'X-API-Key: dev-secret-key' \
  -d '{"fullName":"Ayse Yilmaz","email":"ayse@example.com"}'

# 2) Yönetici: müşteri için anahtar üret (yanıttaki apiKey bir daha gösterilmez)
curl -X POST http://localhost:8080/api/v1/customers/1/api-key \
  -H 'X-API-Key: dev-secret-key'

# 3) Müşteri: kendi anahtarıyla hesap aç
curl -X POST http://localhost:8080/api/v1/customers/1/accounts \
  -H 'Content-Type: application/json' \
  -H 'X-API-Key: lk_...' \
  -d '{"currency":"TRY"}'
```

## Yerelde çalıştırma

Gereksinimler: JDK 21 ve Docker (veritabanı için). Maven kurmanız gerekmez, projedeki Maven Wrapper kullanılır.

```bash
docker compose up -d db
./mvnw spring-boot:run
```

Windows için:

```powershell
mvnw.cmd spring-boot:run
```

Ortam değişkenleri (hepsi isteğe bağlı, varsayılanlar yerel kurulum içindir):

| Değişken | Varsayılan | Açıklama |
|---|---|---|
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | `jdbc:postgresql://localhost:5432/ledger`, `ledger`, `ledger` | Veritabanı bağlantısı |
| `API_KEY` | `dev-secret-key` | Yönetici anahtarı |
| `DB_POOL_SIZE` | `20` | Bağlantı havuzu üst sınırı |
| `DB_LOCK_TIMEOUT` | `3s` | Bir satır kilidini en fazla bu kadar bekle, sonra yeniden dene |
| `DB_STATEMENT_TIMEOUT` | `15s` | Tek bir sorgunun en uzun süresi |
| `RATE_LIMIT_ENABLED`, `RATE_LIMIT_CAPACITY`, `RATE_LIMIT_PER_SECOND` | `true`, `100`, `50` | Anahtar başına hız sınırı |

Şema, uygulama açılışında Flyway ile otomatik kurulur (`src/main/resources/db/migration`).

## Testler

```bash
./mvnw test
./mvnw verify
```

Windows için:

```powershell
mvnw.cmd test
mvnw.cmd verify
```

`verify` birim testleri, entegrasyon testlerini, mimari kurallarını ve kapsam eşiğini birlikte çalıştırır. Kapsam raporu: `target/site/jacoco-merged/index.html` (birim + entegrasyon birleşik; şu an satır ~%91, dal ~%77). Her push'ta aynı adımlar GitHub Actions'ta da çalışır.

- `*Test` sınıfları (veritabanı yok): domain kuralları (`AccountTest`), servis mantığı ve yeniden deneme (`MoneyMovementServiceTest`, `PostingServiceTest`, `FailureRecorderTest`, `ReportServiceTest`), hız sınırı (`RateLimiterTest`), web katmanı (`TransactionControllerTest`: durum kodları, validasyon, hata gövdesi) ve katman kuralları (`ArchitectureTest`).
- `*IT` sınıfları gerçek bir PostgreSQL üzerinde çalışır:
  - `ConcurrencyIT`: karşılıklı paralel transferlerde deadlock olmaması ve toplam paranın korunması, eşzamanlı çekimde bakiyenin eksiye düşmemesi, aynı idempotency key'in yalnızca bir kez uygulanması
  - `LockContentionIT`: başka bir transaction satırı kilitli tutarken yeniden denemenin başarıya ulaşması ya da `409 ACCOUNT_BUSY` dönmesi
  - `BatchTransferIT`: atomik modda geri alma, bağımsız modda kalem bazlı sonuç, toplu idempotency
  - `TransactionHistoryIT`: tüm filtreler, sıralama, boşluksuz/tekrarsız sayfalama
  - `ReportIT`: özet, dönemsel, hesap ve durum raporlarının tutarları
  - `TransactionLogIT`: işlem tablosunun `DELETE`/`UPDATE`/`TRUNCATE`'e karşı korunması
  - `AccessControlIT`, `RequestPipelineIT`: yetkilendirme, `401/403/429`, istek kimliği, güvenlik başlıkları

**Docker olmadan entegrasyon testi:** Varsayılan olarak Testcontainers bir PostgreSQL konteyneri açar. Docker yoksa mevcut bir PostgreSQL'e yönlendirilebilir:

```bash
TEST_DB_URL=jdbc:postgresql://localhost:5432/ledger_test TEST_DB_USER=ledger TEST_DB_PASSWORD=ledger ./mvnw verify
```

- Entegrasyon testlerindeki loglarda görünen `duplicate key value violates unique constraint` satırları hata değildir: eşzamanlı aynı anahtarlı isteklerin veritabanı `UNIQUE` kısıtına çarpması beklenen davranıştır, kod bunu yakalayıp kazananın sonucunu döndürür.

## Yük testi

```bash
# Hız sınırını yükselterek uygulamayı başlatın, sonra:
python3 loadtest/load_test.py --url http://localhost:8080 --key dev-secret-key --accounts 20 --threads 32 --requests 5000
```

Script hesaplar oluşturur, çok sayıda thread'den rastgele (karşılıklı yönler dahil) transfer gönderir, sonra **toplam paranın değişmediğini** doğrular ve gecikme yüzdeliklerini yazar. Ölçüm sonuçları: [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md#8-performans-ve-ölçeklenebilirlik).

## Proje yapısı

```text
src/main/java/com/example/ledger
├── customer/     müşteri oluşturma, güncelleme, listeleme
├── account/      hesap, bakiye kuralları, aktif/pasif durumu
├── transaction/  para hareketleri, işlem geçmişi
├── report/       raporlar (SQL tarafında toplulaştırma)
├── security/     API key doğrulama, sahiplik kuralları, hız sınırı
├── web/          istek kimliği / erişim logu ve güvenlik başlıkları filtreleri
├── common/       hata modeli ve global exception handler
└── config/       Clock ve OpenAPI yapılandırması
src/main/resources
├── db/migration/ Flyway migration'ları (V1–V5)
└── static/       web arayüzü (tek dosya, derleme adımı yok)
loadtest/         yük testi scripti
```

Ayrıntılar: [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) (mimari ve teknik tercihler), [docs/API.md](docs/API.md) (endpoint dokümantasyonu).

## Kısa tasarım özeti

- Para tutarları `NUMERIC(19,4)` ve `BigDecimal` ile tutulur, `double` kullanılmaz. Bakiye `CHECK (balance >= 0)` ile veritabanında da korunur.
- Transfer tek bir veritabanı işleminde yapılır. Hesaplar **her zaman artan id sırasıyla** `SELECT ... FOR UPDATE` ile kilitlenir; böylece A→B ve B→A transferleri aynı anda gelse bile deadlock oluşmaz. Kilit beklemesi `lock_timeout` ile sınırlıdır; aşılırsa işlem geri alınıp sınırlı sayıda yeniden denenir.
- `Idempotency-Key` başlığı gönderilirse aynı istek tekrarlandığında para ikinci kez hareket etmez; yarış durumunu `UNIQUE` kısıtı çözer.
- `transactions` tablosu yalnızca eklenir: veritabanı trigger'ları silmeyi, tabloyu boşaltmayı ve kesinleşmiş satırların güncellenmesini engeller. Reddedilen denemeler `FAILED` durumuyla saklanır.
- Her istek `X-API-Key` ile doğrulanır; müşteri anahtarları yalnızca kendi verisine erişir, yönetici her şeye erişir. Müşteri anahtarlarının yalnızca SHA-256 özeti saklanır.
- Her işlem satırı, işlemi kimin başlattığını (`initiated_by`: `admin` ya da `customer:<id>`) silinemez biçimde saklar.
- Raporlar `GROUP BY` ile veritabanında, kapsayan indekslerle hesaplanır; işlem geçmişi filtreleme, sıralama ve sayfalama destekler ve tablo büyüklüğünden bağımsız hızdadır.
- Toplu transfer atomik modda tek transaction'da çalışır ve satırları JDBC batch ile yazar.
- Her isteğin bir kimliği vardır; loglar ve hata yanıtları bu kimlikle eşleştirilir.
