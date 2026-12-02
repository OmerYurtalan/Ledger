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

Örnek istek:

```bash
curl -X POST localhost:8080/api/v1/customers \
  -H 'Content-Type: application/json' \
  -d '{"fullName":"Ayse Yilmaz","email":"ayse@example.com"}'
```

## Yerelde çalıştırma

Gereksinimler: JDK 21 ve Docker (veritabanı için). Maven kurmanız gerekmez, projedeki Maven Wrapper kullanılır.

```bash
docker compose up -d db          # sadece veritabanı
./mvnw spring-boot:run           # Windows: mvnw.cmd spring-boot:run
```

Ortam değişkenleri (hepsi isteğe bağlı, varsayılanlar yerel kurulum içindir): `DB_URL`, `DB_USER`, `DB_PASSWORD`.
Şema, uygulama açılışında Flyway ile otomatik kurulur (`src/main/resources/db/migration`).

## Testler

```bash
./mvnw test      # unit testler (Docker gerekmez)      Windows: mvnw.cmd test
./mvnw verify    # unit + integration testler (Docker gerekir)
```

- `*Test` sınıfları: domain kuralları ve servis mantığı (Mockito, veritabanı yok).
- `*IT` sınıfları: Testcontainers ile gerçek bir PostgreSQL üzerinde çalışır. Kapsam: karşılıklı paralel transferlerde deadlock olmaması ve toplam paranın korunması, eşzamanlı çekimde bakiyenin eksiye düşmemesi, aynı idempotency key'in yalnızca bir kez uygulanması, işlem tablosunun `DELETE`/`UPDATE`/`TRUNCATE`'e karşı korunması.
- Entegrasyon testlerindeki loglarda görünen `duplicate key value violates unique constraint` satırları hata değildir: eşzamanlı aynı anahtarlı isteklerin veritabanı `UNIQUE` kısıtına çarpması beklenen davranıştır, kod bunu yakalayıp kazananın sonucunu döndürür.

## Proje yapısı

```
src/main/java/com/example/ledger
├── customer/     müşteri oluşturma, güncelleme, listeleme
├── account/      hesap, bakiye kuralları, aktif/pasif durumu
├── transaction/  para hareketleri, işlem geçmişi
├── report/       raporlar (SQL tarafında toplulaştırma)
├── common/       hata modeli ve global exception handler
└── config/       Clock ve uygulama yapılandırması
```

Ayrıntılar: [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) (mimari ve teknik tercihler), [docs/API.md](docs/API.md) (endpoint dokümantasyonu).

## Kısa tasarım özeti

- Para tutarları `NUMERIC(19,4)` ve `BigDecimal` ile tutulur, `double` kullanılmaz. Bakiye `CHECK (balance >= 0)` ile veritabanında da korunur.
- Transfer tek bir veritabanı işleminde yapılır. Hesaplar **her zaman artan id sırasıyla** `SELECT ... FOR UPDATE` ile kilitlenir; böylece A→B ve B→A transferleri aynı anda gelse bile deadlock oluşmaz.
- `Idempotency-Key` başlığı gönderilirse aynı istek tekrarlandığında para ikinci kez hareket etmez; yarış durumunu `UNIQUE` kısıtı çözer.
- `transactions` tablosu yalnızca eklenir: veritabanı trigger'ları silmeyi, tabloyu boşaltmayı ve kesinleşmiş satırların güncellenmesini engeller. Reddedilen denemeler `FAILED` durumuyla saklanır.
- Raporlar `GROUP BY` ile veritabanında hesaplanır; işlem geçmişi filtreleme, sıralama ve sayfalama destekler.