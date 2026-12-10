# Mimari Tasarım ve Teknik Tercihler

## 1. Katmanlar

```
ApiKeyAuthFilter (kimlik)  ->  Controller (HTTP, validasyon, AccessControl ile yetki)  ->  Service (iş akışı, transaction)  ->  Repository (JPA / SQL)  ->  PostgreSQL
                                                                                              |
                                                                                         Domain (Account: bakiye kuralları)
```

Özellik bazlı paketleme kullanıldı (`customer`, `account`, `transaction`, `report`, `security`, `common`, `config`). Bir özelliği değiştirmek tek pakette kalır; paketler arası bağımlılık tek yönlüdür (`transaction` -> `account`). Controller'lar yalnızca HTTP'yi bilir, iş kuralları servis ve domain sınıflarındadır (SRP). Servisler arayüze değil somut sınıfa bağımlıdır: tek bir implementasyon için arayüz eklemek karmaşıklık getirirdi, ihtiyaç doğarsa çıkarılır.

Para hareketi akışı üç küçük sınıfa bölündü:

| Sınıf | Sorumluluk |
|---|---|
| `MoneyMovementService` | Giriş noktası. Transaction **dışında**; idempotency kontrolü, başarısızlık kaydı, yarış durumu çözümü. |
| `PostingService` | `@Transactional` çekirdek: kilitle -> doğrula -> bakiyeleri değiştir -> işlem satırını ekle. |
| `FailureRecorder` | `REQUIRES_NEW` ile `FAILED` satırı ekler (asıl transaction geri alındığı için ayrı transaction gerekir). |

Bu ayrım bilinçlidir. Aynı sınıf içinden `@Transactional` bir metodu çağırmak Spring'in proxy'sini atlar ve `REQUIRES_NEW` çalışmaz; ayrı sınıflar bu sorunu ortadan kaldırır.

Bakiye kuralları `Account` sınıfının içindedir: bakiye dışarıdan atanamaz, yalnızca `credit` ve `debit` ile değişir. Tutar pozitif olmalı, bakiye eksiye düşemez.

## 2. Veri modeli

```
customers 1 ── n accounts 1 ── n transactions (source_account_id / target_account_id)
```

- `accounts.balance NUMERIC(19,4) CHECK (balance >= 0)`: para tutarları `double` ile değil kesin ondalık tiple (`NUMERIC` / `BigDecimal`) tutulur. Uygulama hatası olsa bile eksi bakiye oluşamaz.
- `transactions`: `reference_no UUID UNIQUE` (benzersiz işlem numarası), `idempotency_key UNIQUE`, `type` ve `status` için CHECK kısıtları, `amount > 0`.
- Tür ile hesap tutarlılığı veritabanında da zorlanır (`chk_tx_accounts`): DEPOSIT yalnızca hedef, WITHDRAW yalnızca kaynak hesabı içerir; TRANSFER ikisini de içerir ve kaynak ile hedef farklıdır.
- `source_balance_after` / `target_balance_after`: her işlemden sonraki bakiye saklanır. Hesap ekstresi ve denetim (bakiye = başarılı işlemlerin toplamı) buradan doğrulanır.
- İşlem durumları: `PENDING`, `SUCCESS`, `FAILED`. Senkron akışta işlem doğrudan son duruma yazılır; `PENDING` ileride asenkron kanallar için ayrılmıştır ve trigger yalnızca `PENDING` satırın güncellenmesine izin verir.
- `customers.api_key_hash VARCHAR(64) UNIQUE`: müşteri API anahtarının yalnızca SHA-256 özeti saklanır; `UNIQUE` kısıtı aynı zamanda anahtar aramasını indeksli yapar.
- Şema Flyway ile yönetilir (`V1` tablolar, `V2` silinmezlik trigger'ları, `V3` müşteri API anahtarı özeti). Uygulanmış bir migration dosyası değiştirilmez, değişiklik yeni bir sürüm dosyasıyla yapılır.

### Silinmezlik

1. İşlem entity'si `@Immutable`: Hibernate satırı güncellemez.
2. `V2` migration'ındaki trigger'lar `DELETE`, `TRUNCATE` ve son durumdaki satırın `UPDATE`'ini reddeder. Uygulamayı atlayan ham bir SQL bile geçmişi bozamaz (`TransactionLogIT` bunu gerçek PostgreSQL üzerinde doğrular).
3. Başarısız işlemler de `FAILED` olarak kayıtta kalır.

### İndeksler (hangi sorgu için)

| İndeks | Sorgu |
|---|---|
| `(source_account_id, created_at DESC)`, `(target_account_id, created_at DESC)` | Hesap geçmişi: `source = ? OR target = ?`. PostgreSQL iki indeksi birleştirebilir. |
| `(currency, created_at)`, `(created_at)` | Rapor sorguları: zaman aralığı taraması |
| `reference_no`, `idempotency_key` (UNIQUE) | İşlem detayı ve idempotency araması |
| `accounts (customer_id)` | Müşterinin hesaplarını listeleme |
| `customers (api_key_hash)` (UNIQUE) | Her istekte anahtardan müşteriyi bulma |

## 3. Eşzamanlılık ve veri tutarlılığı

**Strateji: pessimistic locking (satır kilidi), READ COMMITTED.**

1. `PostingService.post` tek bir veritabanı transaction'ıdır.
2. Etkilenen hesaplar `SELECT ... WHERE id IN (...) ORDER BY id FOR UPDATE` ile kilitlenir. Kilitler **artan id sırasıyla** alınır.
3. Kilit sırası her transferde aynı olduğu için A->B ve B->A aynı anda gelse de döngüsel bekleme (deadlock) oluşmaz. Sıralamayı `MovementCommand.accountIdsInLockOrder()` ve sorgudaki `ORDER BY` birlikte sağlar.
4. READ COMMITTED'da `FOR UPDATE`, kilit açılınca satırın en son commit edilmiş halini okur. Kilitten sonra okunan bakiye günceldir, "kayıp güncelleme" olmaz.
5. Kontrol-sonra-yaz kilidin içinde yapılır: bakiye yeterliliği kontrolü ile düşüm arasına başka işlem giremez.
6. `accounts.version` (`@Version`) ek emniyettir; asıl koruma satır kilididir.

**Elenen alternatifler**

| Alternatif | Neden seçilmedi |
|---|---|
| Optimistic locking + retry | Sık kullanılan hesaplarda çok sayıda çakışma ve yeniden deneme olur. Finansal yazma yolunda deterministik kilit tercih edildi. |
| `SERIALIZABLE` izolasyon | Doğru çalışır ama serileştirme hataları nedeniyle her yerde retry mantığı gerektirir ve verimi düşürür. |
| `UPDATE ... SET balance = balance - ? WHERE balance >= ?` | Tek hesapta iyi çalışır; çift taraflı transferde yine kilit sıralaması gerekir ve domain kuralları (aktif mi, para birimi) SQL'e dağılır. |
| Uygulama içi `synchronized` / dağıtık kilit | Birden fazla instance'ta işe yaramaz; kilidi zaten veritabanı sağlıyor. |

**Kanıt:** `ConcurrencyIT`, gerçek PostgreSQL üzerinde (Testcontainers) şunları doğrular: 4 hesap arasında 16 thread ile 300 karşılıklı transfer deadlock olmadan biter ve toplam para korunur; 100 TL'lik hesaptan 30 paralel çekimde tam 10'u geçer; aynı idempotency key ile 12 eşzamanlı istekten yalnızca biri uygulanır.

## 4. Idempotency

İstemci `Idempotency-Key` başlığı gönderebilir (en fazla 64 karakter).

- Anahtar daha önce kullanıldıysa ve parametreler aynıysa **kayıtlı sonuç** döner (`200`); para tekrar hareket etmez. Yeni işlem `201` döner.
- Aynı anahtar farklı parametrelerle gelirse `409 IDEMPOTENCY_KEY_REUSED`.
- İki istek **aynı anda** gelirse: biri hesap kilidini alıp commit eder, diğeri `idempotency_key UNIQUE` kısıtına çarpar. Kaybeden işlemin tamamı geri alınır ve `MoneyMovementService` kazananın sonucunu döndürür. Kontrol için veritabanı kısıtı kullanılır, çünkü "önce kontrol et sonra yaz" yarış durumunda tek başına yeterli değildir.
- `FAILED` bir işlemin anahtarı da saklanır; aynı anahtarla gelen istek aynı `FAILED` kaydını görür. Yeni deneme için yeni anahtar kullanılmalıdır.
- Anahtar isteğe bağlıdır. Gönderilmezse koruma yoktur (bilinen sınır, bölüm 7).

## 5. Kimlik doğrulama ve yetkilendirme

Her `/api/**` isteği `X-API-Key` başlığıyla doğrulanır. Swagger UI, OpenAPI dokümanı, statik arayüz ve `actuator/health` anahtarsız açıktır.

- **Kimlik:** `ApiKeyAuthFilter` (`OncePerRequestFilter`) anahtarı okur ve sonucu `AuthPrincipal` olarak isteğe yazar. İki tür anahtar vardır: yapılandırmadan gelen **yönetici anahtarı** ve yönetici tarafından üretilen **müşteri anahtarı**. Anahtar yoksa ya da geçersizse `401 UNAUTHORIZED` döner; ret loga yazılır.
- **Yönetici anahtarı** sabit sürede karşılaştırılır (`MessageDigest.isEqual`), böylece zamanlama farkından sızmaz. Uygulama, anahtar tanımsız ya da boşsa açılmaz.
- **Müşteri anahtarı** 256 bit rastgeledir (`SecureRandom`, `lk_` öneki). Veritabanında yalnızca SHA-256 özeti saklanır; anahtar üretildiği yanıtta bir kez gösterilir. Anahtar yüksek entropili rastgele bir değer olduğu için parola gibi yavaş bir özet fonksiyonu (bcrypt vb.) gerekmez; hızlı özet, istek başına maliyeti düşük tutar. Aynı müşteri için yeniden anahtar üretmek eskisini geçersiz kılar (`AccessControlIT`).
- **Yetkilendirme:** `AccessControl` sahiplik kurallarını tek yerde toplar ve controller'lar çağırır: yönetici her şeyi yapar; müşteri yalnızca kendi kaydına, kendi hesaplarına ve bu hesapları ilgilendiren işlemlere erişir. Transferde yetki yalnızca **kaynak** hesap için aranır, hedef başka müşteriye ait olabilir. Yetkisizlik `403 FORBIDDEN` döner.
- **Neden Spring Security değil:** iki rol ve tek bir başlık için ayrı bir güvenlik çatısı gereksiz karmaşıklık getirirdi; kurallar tek sınıfta okunur ve test edilir. Rol ve kaynak sayısı artarsa Spring Security'ye geçmek doğru adımdır.

## 6. Hata yönetimi

- Tek tip hata gövdesi: `{timestamp, status, code, message, path, violations[]}`. `code` makine okunur sabittir (`INSUFFICIENT_FUNDS`, `ACCOUNT_INACTIVE`, ...). Tüm hatalar `GlobalExceptionHandler` içinde tek yerden eşlenir.
- HTTP eşlemesi: kimlik doğrulama hatası `401` (filtrede üretilir, aynı hata gövdesiyle), yetki hatası `403`, validasyon ve biçim hatası `400`, bulunamadı `404`, çakışma `409`, iş kuralı ihlali `422`, beklenmeyen hata `500`. `500`'de ayrıntı yalnızca loga yazılır, istemciye sızmaz.
- Girdi doğrulama Bean Validation ile yapılır; bilinmeyen JSON alanları sessizce yok sayılmaz, `400` döner (`fail-on-unknown-properties`). Sıralanabilir alanlar beyaz listeyle sınırlıdır.
- İş kuralı nedeniyle reddedilen para hareketleri `FAILED` durumuyla işlem geçmişine yazılır.
- Veritabanı `UNIQUE` ihlalleri (`DataIntegrityViolationException`) `409 DATA_CONFLICT` olarak döner.

## 7. Performans ve bilinen sınırlar

- Kilit süresi kısadır: transaction yalnızca kilitle-doğrula-yaz adımlarını içerir, dış çağrı yoktur.
- Geçmiş sorgusu sayfalı ve sıralıdır, raporlar veritabanında `GROUP BY` ile toplulaştırılır; uygulamaya yalnızca özet satırlar gelir.
- `spring.jpa.open-in-view=false`: veritabanı bağlantısı yalnızca servis katmanında tutulur.
- Uygulama durumsuzdur; tutarlılık veritabanı kilitlerine dayandığı için birden fazla instance güvenle çalışabilir.

**Bilinçli olarak kapsam dışı bırakılanlar**

- **Kimlik doğrulama basit tutuldu.** Tek bir yönetici anahtarı ve müşteri başına tek anahtar vardır; kullanıcı girişi, oturum, OAuth2/JWT, anahtar son kullanma tarihi ve çoklu yönetici rolü yok. Anahtar bir taşıyıcı sırdır: üretimde yalnızca TLS üzerinden kullanılmalıdır. Hatalı anahtar denemelerine hız sınırı da yok.
- **Kilit zaman aşımı sınırı yok.** Kilit beklemesi veritabanı varsayılanına bağlıdır. Üretimde `lock_timeout` tanımlanıp zaman aşımı `409` olarak döndürülmelidir.
- **Bağlantı havuzu ve toplu yazma ayarları varsayılan.** Yük testine göre Hikari havuz boyutu ve Hibernate `batch_size` ayarlanmalıdır.
- **`Idempotency-Key` isteğe bağlı.** Zorunlu yapmak tek satırlık bir değişikliktir (`required = true`).
- Çok yüksek hacimde `transactions` tablosu zamana göre partition edilebilir; ağır raporlar read replica veya özet tablolara taşınabilir.
- Hesap geçmişi `source OR target` ile okunuyor. Çok büyük hacimde her işlem için iki satırlık bir `ledger_entries` tablosu (çift taraflı muhasebe) geçmişi tek indekse indirir.
- Farklı para birimleri arası transfer desteklenmiyor (`CURRENCY_MISMATCH`); kur dönüşümü kapsam dışı.
- Asenkron işlem akışı (`PENDING`) ve olay yayınlama (outbox) eklenmedi; şema buna hazırdır.
