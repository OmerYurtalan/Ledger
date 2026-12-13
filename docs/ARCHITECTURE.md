# Mimari Tasarım ve Teknik Tercihler

## 1. Katmanlar

```
RequestLoggingFilter (request-id, access log) -> SecurityHeadersFilter -> ApiKeyAuthFilter (kimlik) -> RateLimitFilter
   -> Controller (HTTP, validasyon, AccessControl ile yetki)
   -> Service (iş akışı, transaction sınırı)
   -> Repository (JPA / JDBC SQL) -> PostgreSQL
              |
        Domain (Account: bakiye kuralları, MovementCommand: istek kuralları)
```

Özellik bazlı paketleme kullanıldı (`customer`, `account`, `transaction`, `report`, `security`, `common`, `web`, `config`). Bir özelliği değiştirmek tek pakette kalır; paketler arası bağımlılık tek yönlüdür (`transaction` -> `account`). Controller'lar yalnızca HTTP'yi bilir, iş kuralları servis ve domain sınıflarındadır (SRP). Servisler arayüze değil somut sınıfa bağımlıdır: tek bir implementasyon için arayüz eklemek karmaşıklık getirirdi, ihtiyaç doğarsa çıkarılır.

Para hareketi akışı tek sorumluluklu küçük sınıflara bölündü:

| Sınıf | Sorumluluk |
|---|---|
| `MovementCommand` | Hareketin kendisi (record). Veritabanı gerektirmeyen kuralları (`validate()`: anahtar uzunluğu, aynı hesaba transfer) ve kilit sırasını bilir. |
| `MoneyMovementService` | Tekil hareketlerin giriş noktası. Transaction **dışında**: idempotency kontrolü, yarış durumu çözümü, başarısızlık kaydı. |
| `BatchTransferService` | Toplu transferin giriş noktası: atomik ya da bağımsız mod, kalem bazlı idempotency. |
| `PostingService` | `@Transactional` çekirdek: kilitle -> doğrula -> bakiyeleri değiştir -> işlem satır(lar)ını ekle. `post` tekil, `postAll` toplu. |
| `LockConflictRetrier` | Kilit çakışmasını (lock timeout / deadlock kurbanı) sınırlı sayıda, yeni bir transaction'da yeniden dener. |
| `FailureRecorder` | `REQUIRES_NEW` ile `FAILED` satırı ekler; kayıt hatası asıl iş hatasını asla örtmez. |

Bu ayrım bilinçlidir. Transaction sınırı `PostingService`'te olduğu için üst katman (a) geri alınmış bir denemeyi temiz bir transaction'da tekrarlayabilir, (b) `UNIQUE` çakışmasını geri alma sonrasında yakalayıp kazananın sonucunu döndürebilir. `FailureRecorder` ayrı transaction'ı `TransactionTemplate` ile programatik açar: aynı sınıf içinden `@Transactional` metot çağırmak Spring proxy'sini atlayıp `REQUIRES_NEW`'i sessizce devre dışı bırakırdı.

**Katman kuralları test ile korunur** (`ArchitectureTest`, ArchUnit): controller'lar repository'ye erişemez; servisler HTTP/servlet sınıflarını ve controller'ları bilemez; entity'ler Spring'e bağımlı olamaz; `common` hiçbir özellik paketine bağımlı olamaz; `report` paketi para hareket ettiren servisleri kullanamaz; alan enjeksiyonu (`@Autowired` field) yasaktır. Kural ihlali build'i kırar.

Bakiye kuralları `Account` sınıfının içindedir: bakiye dışarıdan atanamaz, yalnızca `credit` ve `debit` ile değişir. Tutar pozitif olmalı, bakiye eksiye düşemez.

## 2. Veri modeli

```
customers 1 ── n accounts 1 ── n transactions (source_account_id / target_account_id)
```

- `accounts.balance NUMERIC(19,4) CHECK (balance >= 0)`: para tutarları `double` ile değil kesin ondalık tiple (`NUMERIC` / `BigDecimal`) tutulur. Uygulama hatası olsa bile eksi bakiye oluşamaz.
- `transactions`: `reference_no UUID UNIQUE` (benzersiz işlem numarası), `idempotency_key UNIQUE`, `type` ve `status` için CHECK kısıtları, `amount > 0`.
- Tür ile hesap tutarlılığı veritabanında da zorlanır (`chk_tx_accounts`): DEPOSIT yalnızca hedef, WITHDRAW yalnızca kaynak hesabı içerir; TRANSFER ikisini de içerir ve kaynak ile hedef farklıdır.
- `source_balance_after` / `target_balance_after`: her işlemden sonraki bakiye saklanır. Hesap ekstresi ve denetim (bakiye = başarılı işlemlerin toplamı) buradan doğrulanır.
- `initiated_by`: işlemi başlatan çağıran (`admin` ya da `customer:<id>`). Kimin ne yaptığı yalnızca log'da değil, silinemeyen işlem kaydında da durur; başarısız denemeler için de yazılır.
- İşlem durumları: `PENDING`, `SUCCESS`, `FAILED`. Senkron akışta işlem doğrudan son duruma yazılır; `PENDING` ileride asenkron kanallar için ayrılmıştır ve trigger yalnızca `PENDING` satırın güncellenmesine izin verir.
- `customers.api_key_hash VARCHAR(64) UNIQUE`: müşteri API anahtarının yalnızca SHA-256 özeti saklanır; `UNIQUE` kısıtı aynı zamanda anahtar aramasını indeksli yapar.
- Şema Flyway ile yönetilir: `V1` tablolar, `V2` silinmezlik trigger'ları, `V3` müşteri API anahtarı özeti, `V4` sorgu planlarına göre yeniden şekillenen indeksler, `V5` işlem id'lerinin 50'lik bloklarla ayrılması (JDBC batch için), `V6` işlemi başlatanın kaydı (`initiated_by`). Uygulanmış bir migration dosyası değiştirilmez, değişiklik yeni bir sürüm dosyasıyla yapılır.

### Silinmezlik

1. İşlem entity'si `@Immutable`: Hibernate satırı güncellemez.
2. `V2` migration'ındaki trigger'lar `DELETE`, `TRUNCATE` ve son durumdaki satırın `UPDATE`'ini reddeder. Uygulamayı atlayan ham bir SQL bile geçmişi bozamaz (`TransactionLogIT` bunu gerçek PostgreSQL üzerinde doğrular).
3. Başarısız işlemler de `FAILED` olarak kayıtta kalır.

### İndeksler (hangi sorgu için)

İndeksler, 1 milyon satırlık `transactions` tablosunda `EXPLAIN ANALYZE` ile ölçülerek `V4`'te yeniden şekillendirildi.

| İndeks | Sorgu | Neden bu biçim |
|---|---|---|
| `(source_account_id, created_at DESC, id DESC)`, `(target_account_id, created_at DESC, id DESC)` — partial, `IS NOT NULL` | Hesap geçmişi | Sıralama + `id` eşitlik bozucu indeksle birebir aynı; sayfa sıralama yapılmadan indeksten okunur. Partial: yükleme satırlarında kaynak, çekim satırlarında hedef boştur, indekse girmez. |
| `(currency, created_at) INCLUDE (type, status, amount)` | Özet ve dönemsel rapor | Kapsayan (covering) indeks: toplamlar **index-only scan** ile tabloya hiç gitmeden hesaplanır. |
| `(created_at) INCLUDE (status)` | Başarı istatistiği | Index-only scan. |
| `(created_at) INCLUDE (failure_reason) WHERE status = 'FAILED'` | En sık hata nedenleri | Başarısız satırlar tablonun küçük bir kısmı; partial indeks çok küçük kalır. |
| `reference_no`, `idempotency_key` (UNIQUE) | İşlem detayı ve idempotency araması | |
| `accounts (customer_id)` | Müşterinin hesaplarını listeleme | |
| `customers (api_key_hash)` (UNIQUE) | Her istekte anahtardan müşteriyi bulma | |

### Hesap geçmişi sorgusu: ölçülen bir sorun ve çözümü

Doğal sorgu `WHERE source_account_id = ? OR target_account_id = ? ORDER BY created_at DESC LIMIT 20` idi. 1M satırda ölçüm:

| Hesap | `OR` sorgusu | `UNION ALL` sorgusu |
|---|---|---|
| Az işlemi olan hesap (5 satır) | **417 ms** — planlayıcı `LIMIT` yüzünden genel `created_at` indeksini geriye doğru tarayıp filtreliyor | **0,2 ms** |
| Yoğun hesap (1000 satır, filtreli, 6. sayfa) | 2–5 ms | 0,7 ms |

`TransactionHistoryRepository` sorguyu iki dala böler: her dal kendi `(hesap, created_at, id)` indeksini sırayla okuyup `offset + size` satırda durur, iki kısa liste birleştirilir. Maliyet tablonun büyüklüğüne değil sayfaya bağlıdır. Dinamik filtreler her zaman bind parametresidir; sıralama sütunu enum beyaz listesinden gelir (SQL enjeksiyonu yok). Derin sayfalama maliyetli olduğu için `page × size ≤ 10.000` sınırı vardır; daha büyük ihtiyaç için keyset (imleç) sayfalamaya geçilmelidir.

## 3. Eşzamanlılık ve veri tutarlılığı

**Strateji: pessimistic locking (satır kilidi), READ COMMITTED.**

1. `PostingService.post` tek bir veritabanı transaction'ıdır.
2. Etkilenen hesaplar `SELECT ... WHERE id IN (...) ORDER BY id FOR UPDATE` ile kilitlenir. Kilitler **artan id sırasıyla** alınır.
3. Kilit sırası her transferde aynı olduğu için A->B ve B->A aynı anda gelse de döngüsel bekleme (deadlock) oluşmaz. Sıralamayı `MovementCommand.accountIdsInLockOrder()` ve sorgudaki `ORDER BY` birlikte sağlar.
4. READ COMMITTED'da `FOR UPDATE`, kilit açılınca satırın en son commit edilmiş halini okur. Kilitten sonra okunan bakiye günceldir, "kayıp güncelleme" olmaz.
5. Kontrol-sonra-yaz kilidin içinde yapılır: bakiye yeterliliği kontrolü ile düşüm arasına başka işlem giremez.
6. `accounts.version` (`@Version`) ek emniyettir; asıl koruma satır kilididir. Çakışırsa `409 CONCURRENT_MODIFICATION` döner.
7. **Kilit bekleme süresi sınırlıdır:** her bağlantı `lock_timeout = 3s` ile açılır (`DB_LOCK_TIMEOUT`). Süre aşılırsa ya da PostgreSQL işlemi deadlock kurbanı seçerse transaction'ın tamamı geri alınır; `LockConflictRetrier` artan beklemeyle (50 ms, 100 ms) en fazla 3 kez yeniden dener. Yine olmazsa `409 ACCOUNT_BUSY` + `Retry-After` döner. Hiçbir şey yazılmadığı için istemci aynı `Idempotency-Key` ile güvenle tekrar deneyebilir. İş kuralı hataları (yetersiz bakiye vb.) **asla** tekrar denenmez. `LockContentionIT` bunu gerçek PostgreSQL'de doğrular: kilit kısa tutulursa deneme başarılı olur, uzun tutulursa 409 döner ve bakiye değişmez.
8. **Sorgu süresi sınırlıdır:** `statement_timeout = 15s`; çok geniş bir rapor aralığı bağlantıyı uzun süre tutamaz.
9. **Toplu transferde** (`postAll`) tüm kalemlerin hesapları tek sorguda, yine artan id sırasıyla kilitlenir; kalemler sırayla uygulanır ve bakiye kontrolleri birikimli yapılır (aynı hesaptan ardışık çekimler doğru sonuçlanır).

**Elenen alternatifler**

| Alternatif | Neden seçilmedi |
|---|---|
| Optimistic locking + retry | Sık kullanılan hesaplarda çok sayıda çakışma ve yeniden deneme olur. Finansal yazma yolunda deterministik kilit tercih edildi; retry yalnızca nadir durum (kilit zaman aşımı) için var. |
| `SERIALIZABLE` izolasyon | Doğru çalışır ama serileştirme hataları nedeniyle her yerde retry mantığı gerektirir ve verimi düşürür. |
| `UPDATE ... SET balance = balance - ? WHERE balance >= ?` | Tek hesapta iyi çalışır; çift taraflı transferde yine kilit sıralaması gerekir ve domain kuralları (aktif mi, para birimi) SQL'e dağılır. |
| Uygulama içi `synchronized` / dağıtık kilit | Birden fazla instance'ta işe yaramaz; kilidi zaten veritabanı sağlıyor. |

**Kanıt:** `ConcurrencyIT`, gerçek PostgreSQL üzerinde şunları doğrular: 4 hesap arasında 16 thread ile 300 karşılıklı transfer deadlock olmadan biter ve toplam para korunur; 100 TL'lik hesaptan 30 paralel çekimde tam 10'u geçer; aynı idempotency key ile 12 eşzamanlı istekten yalnızca biri uygulanır. Yük testi (bölüm 8) aynı değişmezi HTTP üzerinden binlerce istekle doğrular.

## 4. Idempotency

İstemci `Idempotency-Key` başlığı gönderebilir (en fazla 64 karakter).

- Anahtar daha önce kullanıldıysa ve parametreler aynıysa **kayıtlı sonuç** döner (`200`); para tekrar hareket etmez. Yeni işlem `201` döner.
- Aynı anahtar farklı parametrelerle gelirse `409 IDEMPOTENCY_KEY_REUSED`.
- İki istek **aynı anda** gelirse: biri hesap kilidini alıp commit eder, diğeri `idempotency_key UNIQUE` kısıtına çarpar. Kaybeden işlemin tamamı geri alınır ve `MoneyMovementService` kazananın sonucunu döndürür. Kontrol için veritabanı kısıtı kullanılır, çünkü "önce kontrol et sonra yaz" yarış durumunda tek başına yeterli değildir.
- `FAILED` bir işlemin anahtarı da saklanır; aynı anahtarla gelen istek aynı `FAILED` kaydını görür. Yeni deneme için yeni anahtar kullanılmalıdır.
- Anahtar isteğe bağlıdır. Gönderilmezse koruma yoktur (bilinen sınır, bölüm 9).
- **Toplu transferde** kalem *i*, `<anahtar>:<i>` ile saklanır. Atomik modda tüm kalemler kayıtlıysa sonuçlar `replayed: true` ile döner; yalnızca bir kısmı kayıtlıysa anahtar başka bir toplu istekte kullanılmış demektir (`409`). Eşzamanlı iki aynı toplu istekte kaybeden `UNIQUE` kısıtına çarpar ve kazananın sonucunu alır. Atomik toplu istek iş kuralıyla reddedilirse başarısızlık kaydı anahtarsız yazılır: işlem hiç gerçekleşmediği için düzeltilmiş istek aynı anahtarla tekrar gönderilebilir.

## 5. Kimlik doğrulama ve yetkilendirme

Her `/api/**` isteği `X-API-Key` başlığıyla doğrulanır. Swagger UI, OpenAPI dokümanı, statik arayüz ve `actuator/health` anahtarsız açıktır.

- **Kimlik:** `ApiKeyAuthFilter` (`OncePerRequestFilter`) anahtarı okur ve sonucu `AuthPrincipal` olarak isteğe yazar. İki tür anahtar vardır: yapılandırmadan gelen **yönetici anahtarı** ve yönetici tarafından üretilen **müşteri anahtarı**. Anahtar yoksa ya da geçersizse `401 UNAUTHORIZED` döner; ret loga yazılır.
- **Yönetici anahtarı** sabit sürede karşılaştırılır (`MessageDigest.isEqual`), böylece zamanlama farkından sızmaz. Uygulama, anahtar tanımsız ya da boşsa açılmaz.
- **Müşteri anahtarı** 256 bit rastgeledir (`SecureRandom`, `lk_` öneki). Veritabanında yalnızca SHA-256 özeti saklanır; anahtar üretildiği yanıtta bir kez gösterilir. Anahtar yüksek entropili rastgele bir değer olduğu için parola gibi yavaş bir özet fonksiyonu (bcrypt vb.) gerekmez; hızlı özet, istek başına maliyeti düşük tutar. Aynı müşteri için yeniden anahtar üretmek eskisini geçersiz kılar (`AccessControlIT`).
- **Yetkilendirme:** `AccessControl` sahiplik kurallarını tek yerde toplar ve controller'lar çağırır: yönetici her şeyi yapar; müşteri yalnızca kendi kaydına, kendi hesaplarına ve bu hesapları ilgilendiren işlemlere erişir. Transferde yetki yalnızca **kaynak** hesap için aranır, hedef başka müşteriye ait olabilir. Yetkisizlik `403 FORBIDDEN` döner.
- **Hız sınırı:** `RateLimitFilter`, kimlik doğrulamadan sonra çalışır ve her anahtar için bir token bucket tutar (varsayılan: anlık 100 istek, sonra saniyede 50). Aşılırsa `429 RATE_LIMITED` + `Retry-After`. Sınır IP'ye değil anahtara bağlıdır; NAT arkasındaki farklı müşteriler birbirini etkilemez. Bellek sınırlıdır, çünkü yalnızca doğrulanmış çağıranlar (yönetici + mevcut müşteriler) kova alır. Bu tek instance'ı korur; çok instance'ta aynı kural gateway'e ya da Redis gibi paylaşımlı bir depoya taşınmalıdır.
- **Neden Spring Security değil:** iki rol ve tek bir başlık için ayrı bir güvenlik çatısı gereksiz karmaşıklık getirirdi; kurallar tek sınıfta okunur ve test edilir. Rol ve kaynak sayısı artarsa Spring Security'ye geçmek doğru adımdır.

- **Zayıf yönetici anahtarına karşı:** `prod` profilinde yönetici anahtarı yerel varsayılan (`dev-secret-key`) ya da 32 karakterden kısaysa uygulama açılışta durur (fail fast). Yerelde ve Docker Compose'da çalışmaya devam eder, ama log'a uyarı yazar.

## 6. Hata yönetimi

- Tek tip hata gövdesi: `{timestamp, status, code, message, path, requestId, violations[]}`. `code` makine okunur sabittir (`INSUFFICIENT_FUNDS`, `ACCOUNT_INACTIVE`, ...). Tüm hatalar `GlobalExceptionHandler` içinde tek yerden eşlenir.
- HTTP eşlemesi: kimlik doğrulama hatası `401` (filtrede üretilir, aynı hata gövdesiyle), yetki hatası `403`, validasyon ve biçim hatası `400`, bulunamadı `404`, çakışma `409`, iş kuralı ihlali `422`, beklenmeyen hata `500`. `500`'de ayrıntı yalnızca loga yazılır, istemciye sızmaz.
- Girdi doğrulama Bean Validation ile yapılır; bilinmeyen JSON alanları sessizce yok sayılmaz, `400` döner (`fail-on-unknown-properties`). Sıralanabilir alanlar beyaz listeyle sınırlıdır.
- İş kuralı nedeniyle reddedilen para hareketleri `FAILED` durumuyla işlem geçmişine yazılır.
- Veritabanı `UNIQUE` ihlalleri (`DataIntegrityViolationException`) `409 DATA_CONFLICT` olarak döner.
- Kilit çakışmaları `409 ACCOUNT_BUSY` (+`Retry-After`), optimistic lock çakışması `409 CONCURRENT_MODIFICATION`, hız sınırı `429 RATE_LIMITED` (+`Retry-After`) olarak döner. Filtrelerde oluşan hatalar (`401`, `429`) da `ApiErrorWriter` üzerinden aynı gövdeyle yazılır.

## 7. Loglama ve izlenebilirlik

- `RequestLoggingFilter` zincirin ilk filtresidir: her isteğe bir kimlik verir (istemcinin `X-Request-Id`'si güvenli biçimdeyse o, değilse UUID), bunu MDC'ye koyar ve yanıt başlığına yazar. Kimlik doğrulandıktan sonra çağıran (`admin` / `customer:42`) da MDC'ye eklenir. Böylece **her log satırında** `[requestId] [principal]` bulunur; bir istek kimliğiyle `grep` yapmak o isteğin tüm hikâyesini verir.
- İstemciden gelen kimlik yalnızca kısa ve zararsız karakterlerdeyse kabul edilir; satır sonu içeren bir değer log satırı sahteciliğine (log injection) izin vermez.
- Her API çağrısı için tek satır erişim logu: metot, yol, durum kodu, süre.
- Hata gövdesindeki `requestId` sayesinde kullanıcı bir hatayı bildirdiğinde ilgili log satırları doğrudan bulunur.
- Loglara sır yazılmaz: anahtarın kendisi değil yalnızca çağıranın etiketi loglanır. Para hareketleri referans numarası, tutar ve para birimiyle loglanır.
- Güvenlik başlıkları (`SecurityHeadersFilter`): `nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy: no-referrer`, API yanıtlarında `Cache-Control: no-store` (bakiye ve anahtar içeren yanıtlar ara katmanlarda saklanmaz).

## 8. Performans ve ölçeklenebilirlik

- Kilit süresi kısadır: transaction yalnızca kilitle-doğrula-yaz adımlarını içerir, dış çağrı yoktur.
- Raporlar veritabanında `GROUP BY` / `FILTER` ile toplulaştırılır ve kapsayan indekslerle index-only scan olarak çalışır; JVM'e yalnızca birkaç özet satır gelir. Tablo ne kadar büyürse büyüsün bellek kullanımı sabittir.
- Geçmiş sorgusu sayfa başına sınırlı satır okur (yukarıdaki `UNION ALL` tasarımı), sayfa boyutu en fazla 100'dür.
- **Toplu işlem:** atomik toplu transferde N kalem için tek kilit sorgusu ve tek transaction vardır. İşlem id'leri sequence'tan 50'lik bloklarla alınır (`V5`, Hibernate pooled optimizer) ve `hibernate.jdbc.batch_size=50` ile satırlar toplu yazılır. Ölçüm: 100 kalemlik toplu istek 100 ayrı `INSERT` yerine **2 JDBC batch** ile yazıldı (`IDENTITY` id stratejisi batch'i imkânsız kılıyordu).
- **Bağlantı havuzu:** Hikari en fazla 20 bağlantı (`DB_POOL_SIZE`), bağlantı bekleme süresi 5 sn. PostgreSQL'de verim çekirdek başına birkaç bağlantıda zirve yapar; büyük havuz kilit çekişmesini artırır.
- `spring.jpa.open-in-view=false`: veritabanı bağlantısı yalnızca servis katmanında tutulur.
- Uygulama durumsuzdur; tutarlılık veritabanı kilitlerine dayandığı için birden fazla instance güvenle çalışabilir (hız sınırı hariç, bölüm 5).

**Yük testi** (`loadtest/load_test.py`, yalnızca Python standart kütüphanesi). 2 çekirdekli tek makinede, uygulama + PostgreSQL + yük üreticisi aynı makinedeyken:

| Senaryo | Sonuç |
|---|---|
| 20 hesap, 32 eşzamanlı istemci, 5.000 rastgele transfer | ~240 istek/sn, p50 113 ms, p95 271 ms, p99 416 ms; 4.963 başarılı, 37 yetersiz bakiye (`422`), **0 adet 5xx**, toplam para birebir korundu |
| Yalnızca 2 hesap, iki yönde, 32 eşzamanlı istemci, 2.000 transfer (en kötü kilit çekişmesi) | ~240 istek/sn, p95 244 ms; **deadlock yok, `409` yok**, toplam para korundu |

Rakamlar mutlak kapasite değil davranış kanıtıdır: aynı makineyi paylaşan üç süreçle ölçüldü. Asıl gösterdiği şey, en kötü çekişmede bile sistemin hata vermeden ve para kaybetmeden serileştiğidir.

## 9. Bilinen sınırlar ve sonraki adımlar

**Bilinçli olarak kapsam dışı bırakılanlar**

- **Kimlik doğrulama basit tutuldu.** Tek bir yönetici anahtarı ve müşteri başına tek anahtar vardır; kullanıcı girişi, oturum, OAuth2/JWT, anahtar son kullanma tarihi ve çoklu yönetici rolü yok. Anahtar bir taşıyıcı sırdır: üretimde yalnızca TLS üzerinden kullanılmalıdır. Hız sınırı doğrulanmış anahtar başınadır; geçersiz anahtar denemeleri sınırlanmaz (anahtarlar 256 bit rastgele olduğu için tahmin edilemez, ama üretimde gateway'de IP bazlı sınır önerilir).
- **Hız sınırı tek instance içindir** (bellekte). Çok instance'ta gateway ya da Redis.
- **`Idempotency-Key` isteğe bağlı.** Zorunlu yapmak tek satırlık bir değişikliktir (`required = true`).
- Çok yüksek hacimde `transactions` tablosu zamana göre partition edilebilir; ağır raporlar read replica veya özet tablolara taşınabilir.
- Hesap geçmişi iki indeks dalıyla okunuyor. Daha da büyük hacimde her işlem için hesap başına bir satır içeren bir `ledger_entries` tablosu (çift taraflı muhasebe) geçmişi tek indekse indirir ve sayım sorgusunu ucuzlatır.
- Geçmişte toplam kayıt sayısı (`totalElements`) her sayfada hesaplanır; çok yoğun hesaplarda bu da maliyetlidir. Keyset sayfalama + "sonraki sayfa var mı" yaklaşımı bunu kaldırır.
- Farklı para birimleri arası transfer desteklenmiyor (`CURRENCY_MISMATCH`); kur dönüşümü kapsam dışı.
- Asenkron işlem akışı (`PENDING`) ve olay yayınlama (outbox) eklenmedi; şema buna hazırdır.
