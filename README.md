# Ledger – Finansal İşlem ve Para Transferi Sistemi

Müşterilerin hesaplarında bakiye tuttuğu; para yükleme, çekme ve hesaplar arası transfer yapabildiği; tüm hareketlerin silinemez biçimde kaydedildiği, eşzamanlı kullanıma dayanıklı bir backend servisi.

**Teknoloji:** Java 21, Spring Boot 3.5, Spring Data JPA (Hibernate), PostgreSQL 16, Flyway, springdoc-openapi, JUnit 5, Mockito, Testcontainers.

## Hızlı başlangıç (Docker Compose)

Gereksinim: Docker Desktop (çalışır durumda).

```bash
docker compose up --build
```

İlk çalıştırmada Maven bağımlılıkları indirildiği için birkaç dakika sürebilir.

- API: http://localhost:8080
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

Üretimde varsayılan anahtar kullanılmamalı; güçlü ve gizli bir anahtar tanımlanmalıdır. Gerçek anahtarları GitHub gibi ortamlarda paylaşmayın.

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

Ortam değişkenleri (hepsi isteğe bağlı, varsayılanlar yerel kurulum içindir): `DB_URL`, `DB_USER`, `DB_PASSWORD`, `API_KEY`.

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

- `*Test` sınıfları: domain kuralları ve servis mantığı (Mockito, veritabanı yok).
- `*IT` sınıfları: Testcontainers ile gerçek bir PostgreSQL üzerinde çalışır. Kapsam: karşılıklı paralel transferlerde deadlock olmaması ve toplam paranın korunması, eşzamanlı çekimde bakiyenin eksiye düşmemesi, aynı idempotency key'in yalnızca bir kez uygulanması, işlem tablosunun `DELETE`/`UPDATE`/`TRUNCATE`'e karşı korunması, yetkilendirme (başkasının hesabına erişimin reddedilmesi, anahtar yenilenince eskisinin geçersiz olması).
- Entegrasyon testlerindeki loglarda görünen `duplicate key value violates unique constraint` satırları hata değildir: eşzamanlı aynı anahtarlı isteklerin veritabanı `UNIQUE` kısıtına çarpması beklenen davranıştır, kod bunu yakalayıp kazananın sonucunu döndürür.

## Proje yapısı

```text
src/main/java/com/example/ledger
├── customer/     müşteri oluşturma, güncelleme, listeleme
├── account/      hesap, bakiye kuralları, aktif/pasif durumu
├── transaction/  para hareketleri, işlem geçmişi
├── report/       raporlar (SQL tarafında toplulaştırma)
├── security/     API key doğrulama filtresi ve sahiplik kuralları
├── common/       hata modeli ve global exception handler
└── config/       Clock ve uygulama yapılandırması
```

Ayrıntılar: [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) (mimari ve teknik tercihler), [docs/API.md](docs/API.md) (endpoint dokümantasyonu).

## Kısa tasarım özeti

- Para tutarları `NUMERIC(19,4)` ve `BigDecimal` ile tutulur, `double` kullanılmaz. Bakiye `CHECK (balance >= 0)` ile veritabanında da korunur.
- Transfer tek bir veritabanı işleminde yapılır. Hesaplar **her zaman artan id sırasıyla** `SELECT ... FOR UPDATE` ile kilitlenir; böylece A→B ve B→A transferleri aynı anda gelse bile deadlock oluşmaz.
- `Idempotency-Key` başlığı gönderilirse aynı istek tekrarlandığında para ikinci kez hareket etmez; yarış durumunu `UNIQUE` kısıtı çözer.
- `transactions` tablosu yalnızca eklenir: veritabanı trigger'ları silmeyi, tabloyu boşaltmayı ve kesinleşmiş satırların güncellenmesini engeller. Reddedilen denemeler `FAILED` durumuyla saklanır.
- Her istek `X-API-Key` ile doğrulanır; müşteri anahtarları yalnızca kendi verisine erişir, yönetici her şeye erişir. Müşteri anahtarlarının yalnızca SHA-256 özeti saklanır.
- Raporlar `GROUP BY` ile veritabanında hesaplanır; işlem geçmişi filtreleme, sıralama ve sayfalama destekler.
