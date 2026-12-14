# Nutka 🎵

Aplikacja na Androida (8.0+) do pobierania muzyki z YouTube do osobnego folderu na telefonie.
Działa na silniku **yt-dlp + FFmpeg** (biblioteka [youtubedl-android](https://github.com/yausername/youtubedl-android)),
nie wymaga klucza API ani logowania.

## Jak pobierać

| Skąd | Co zrobić |
|---|---|
| **Aplikacja YouTube / YouTube Music** | pod filmem **Udostępnij → Pobierz w Nutce**. Pobieranie startuje w tle, a Ty zostajesz w YouTube. |
| **Przeglądarka** (Chrome, Firefox, Samsung Internet…) | menu ⋮ → **Udostępnij → Pobierz w Nutce**, albo zaznacz link i wybierz **Pobierz w Nutce** z menu zaznaczenia. |
| **Zakładka „YouTube” w Nutce** | wbudowana przeglądarka m.youtube.com – otwórz film i naciśnij **Pobierz**. |
| **Zakładka „Szukaj”** | wpisz „wykonawca – tytuł” i wybierz wynik, wklej link(i) albo wklej **listę utworów (jeden w linii)** → *Pobierz listę* pobierze pierwszy wynik dla każdej linii. |

## Bez reklam

Zakładka **YouTube** ma wbudowany bloker reklam – włączony od razu, bez żadnej konfiguracji:

- **reklamy przed filmem i w trakcie** są usuwane z danych odtwarzacza, zanim się załadują;
  jeśli któraś mimo to się pojawi, Nutka ją wycisza, przewija do końca i klika „Pomiń”,
- **banery i promowane pozycje** na stronie głównej, w wynikach wyszukiwania i w proponowanych są ukrywane,
- **połączenia z serwerami reklam** (DoubleClick, AdSense, IMA i setki innych) są odcinane,
- **listy filtrów** (EasyList, lista Petera Lowe'a, Polskie Filtry) aktualizują się same w tle raz dziennie.
  Domen YouTube nie da się zablokować żadną listą, więc błąd na liście nie zepsuje odtwarzania.

Wyłączysz go w **Ustawienia → Blokowanie reklam** (tam też licznik zablokowanych połączeń i ręczna aktualizacja list).
Pobierane pliki audio nigdy nie zawierają reklam – yt-dlp pobiera sam utwór.

Postęp widać w powiadomieniu i w zakładce **Pobrane** (anulowanie, ponawianie, historia).

## Folder i format

- Domyślnie pliki trafiają do **Muzyka/Nutka** (`/storage/emulated/0/Music/Nutka`) i od razu widzą je odtwarzacze muzyki.
- W **Ustawieniach** zmienisz nazwę folderu albo wybierzesz dowolny inny folder (np. na karcie SD).
- Formaty: **MP3** (najlepsza jakość VBR lub 192 kb/s), **M4A/AAC** (oryginał z YouTube), **Opus** (oryginał, najmniejsze pliki).
- Okładka (kwadratowo przycięta miniatura) i tagi: tytuł, wykonawca.

## Gdy pobieranie przestaje działać

YouTube regularnie zmienia stronę. **Ustawienia → Aktualizuj silnik teraz** pobiera najnowsze yt-dlp
(domyślnie dzieje się to automatycznie raz dziennie) – nie trzeba instalować nowej wersji aplikacji.
Nowe yt-dlp jest instalowane tylko wtedy, gdy jego skrót SHA-256 jest na liście `SHA2-256SUMS` z ważnym
podpisem autorów yt-dlp (klucz RSA-4096 `AC0CBBE6848D6A873464AF4E57CF65933B5A7581`, wbudowany w aplikację),
więc podmiana pliku po drodze – nawet przy sfałszowanym certyfikacie HTTPS – nie przejdzie.

## Budowanie APK (GitHub Actions)

1. Utwórz repozytorium na GitHubie i wgraj zawartość tego folderu (gałąź `main`).
2. Workflow **Zbuduj APK** uruchomi się sam (lub ręcznie: *Actions → Zbuduj APK → Run workflow*).
3. Gotowe pliki znajdziesz w **Releases** (wygodnie pobrać prosto na telefon) oraz w artefaktach przebiegu.
   - większość telefonów: `Nutka-…-arm64-v8a.apk`
   - starsze telefony 32-bitowe: `Nutka-…-armeabi-v7a.apk`

**Opcjonalnie – stały klucz podpisu** (żeby nowe wersje instalowały się jako aktualizacja):
wygeneruj klucz `keytool -genkeypair -v -keystore nutka.jks -alias nutka -keyalg RSA -keysize 4096 -validity 10000`
i dodaj sekrety repozytorium: `KEYSTORE_BASE64` (wynik `base64 -w0 nutka.jks`), `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`.
Bez nich APK jest podpisany kluczem debug – działa, ale przy aktualizacji może być trzeba odinstalować starą wersję.

Lokalnie: Android Studio (JDK 17, Android SDK 36) → otwórz folder → *Build → Build APK(s)*.

## Struktura

```
app/src/main/java/pl/nutka/app/
  ShareActivity.kt     – odbiór „Udostępnij” i zaznaczonego tekstu (niewidoczny ekran)
  Downloads.kt         – kolejka pobrań + historia
  DownloadService.kt   – usługa w tle z powiadomieniem postępu
  Engine.kt            – yt-dlp: wyszukiwanie, pobieranie, konwersja, aktualizacja
  YtDlpUpdater.kt      – aktualizacja yt-dlp z weryfikacją podpisu (YtDlpSignature.kt)
  Storage.kt           – zapis do Muzyka/<folder> (MediaStore) lub folderu wybranego przez użytkownika
  AdBlock.kt           – bloker reklam w zakładce YouTube: filtr sieciowy, wstrzykiwanie skryptu, listy filtrów
  AdBlockRules.kt      – reguły blokowania i parser list filtrów (testy: AdBlockRulesTest.kt)
app/src/main/assets/adblock.js – skrypt na stronie YouTube: usuwa reklamy z danych, ukrywa banery, pomija reklamy
  ui/                  – ekrany Compose: Szukaj, YouTube (WebView), Pobrane, Ustawienia
```

## Uwagi

- Logowanie do konta Google we wbudowanej przeglądarce jest blokowane przez Google (to ograniczenie WebView) –
  do przeglądania i pobierania nie jest potrzebne.
- Pobieraj tylko materiały, do których masz prawo. Regulamin YouTube nie zezwala na pobieranie treści bez zgody
  ich właściciela; to narzędzie jest przeznaczone do użytku osobistego, np. dla własnych nagrań i utworów na wolnych licencjach.
