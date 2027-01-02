# DESIGN.md

Project design record. Read before any UI work, update after design decisions.

## Brief

- App and audience: MochiTs, editor teks & gambar komik untuk pengguna Android ponsel; dibuat untuk mengedit komik langsung di layar sentuh.
- Mood (3 words): bersih, tenang, fungsional.
- Modes: light / dark / both (mengikuti sistem atau pilihan di Pengaturan).
- Dynamic color: no (palet biru/putih merek dipertahankan).
- Must keep: palet biru/putih MochiTs (`#0A6EF0` light, `#A9C7FF` dark), font default Material untuk layar shell; `bebas_neue.ttf` hanya untuk editor (di luar cakupan perubahan HomeScreen).

## Color

- Harmony: analogous blue dengan netral putih/biru muda, karena identitas merek adalah biru + putih dan layar shell harus netral agar karya komik tetap menonjol.
- Dominant (about 60%): `BlueBackground #F7F9FF` (light) / `BlueDarkBackground #0F141D` (dark)
- Supporting (about 30%): `BlueSurfaceVariant #EEF2F9`, `BlueSurfaceContainer #F1F5FC`, `BlueSecondary #3F6EA8` (light) / `BlueDarkSurfaceVariant #263243`, `BlueDarkSecondary #B4C7E7` (dark)
- Accent (about 10%): `BluePrimary #0A6EF0` (light) / `BlueDarkPrimary #A9C7FF` (dark)
- Semantic: error `#BA1A1A` (light) / `#FFB4AB` (dark); warning/success belum didefinisikan, jangan karang warna baru.
- Contrast verified with `scripts/contrast.py`: partial, 2026-12-31. Lulus: `onPrimary/primary` 4.67:1, `onSurface/background` 16.85:1, `onSurfaceVariant/background` 7.42:1, `onPrimaryContainer/primaryContainer` 11.31:1, seluruh pasangan dark scheme. Belum lulus: `primary` di atas `surface` 4.43:1 (di bawah AA 4.5:1 untuk teks normal) dan `primary/primaryContainer` 3.74:1; pakai `onSurface` untuk teks kecil dan `onPrimaryContainer` di dalam `primaryContainer` sampai palet diubah.

## Typography

- Heading: Material 3 default (Roboto di Android), weights: SemiBold/Bold.
- Body: Material 3 default (Roboto di Android), weights: Regular/Medium.
- Source: sistem; `res/font/bebas_neue.ttf` khusus editor (tidak dipakai di HomeScreen).
- Aturan: selalu `MaterialTheme.typography.*`; tidak ada `fontSize`/`letterSpacing` ad hoc di layar.

## Shape and spacing

- Radius scale: `MaterialTheme.shapes` 4 / 8 / 12 / 16 / 28 dp (extraSmall/small/medium/large/extraLarge). Tombol utama & field = medium (12dp), tombol ringkas Settings = small (8dp), kartu & dialog = large (16dp) atau extraLarge (28dp) untuk AlertDialog default. Tidak ada `RoundedCornerShape` acak di HomeScreen/SettingsScreen/dialog baru.
- Spacing grid: 4 / 8 dp tokens di `ui/theme/Spacing.kt` (`Spacing.xxs=2, xs=4, sm=8, md=12, lg=16, xl=24, xxl=32`).
- Dimensi komponen di `ui/theme/Spacing.kt` (`Dimens.touchTarget=48dp`, `bottomBarGap=40dp`, `primaryButtonHeight=46dp`, `secondaryButtonHeight=40dp`, `homeCard=144dp`, `colorPreview=40dp`, `swatchVisual=36dp`, `sliderTrackHeight=26dp`). Token Settings: `buttonCompact32/36/40`, `buttonBorder=1dp`, `progressStroke=2dp`, `progressIndicatorHeight=6dp`, `progressIndicatorSize=24dp`, `contentMaxWidth=720dp`.
- Screen padding: 16 dp; touch target: minimal 48 dp; kartu Home 144 dp persegi (rasio 1:1) agar seragam di grid 8 dp. Tinggi visual tombol boleh di bawah 48 dp selama area sentuhnya tetap 48 dp lewat `minimumInteractiveComponentSize()` bawaan Material 3.

## Icons

- Family and style: Material Icons filled/extended 24dp, ikon kecil 16-20dp; tanpa emoji/pictograph.
- Custom icons live in: tidak ada ikon kustom baru.

## Components

- Shared: `Scaffold`, `TopAppBar`, `Button` (satu aksi utama), `OutlinedButton` (aksi sekunder), `TextButton`, `OutlinedTextField`, `FilterChip`, `AlertDialog`, `Card`.
- Home bottom bar: menempel di bawah lewat `Scaffold.bottomBar` dengan jarak 40dp di atas bilah navigasi sistem (`navigationBarsPadding()` + `Dimens.bottomBarGap`); satu tombol utama `Buat Proyek Baru` (filled, tinggi visual 46dp) di bawah, satu baris dua tombol sekunder `Buka Proyek` dan `Impor Gambar` (outlined, tinggi visual 40dp); area sentuh ketiganya tetap 48dp.
- Home empty state: kartu `Belum ada proyek` setinggi isinya (tanpa tinggi minimum), padding internal 16dp.
- CreateProjectDialog: `AlertDialog` dengan kolom `verticalScroll` + `imePadding`; preset rasio 4 chip dalam satu baris; palet cepat 5 kolom lebih rapat (jarak 4dp, sel sentuh minimal 48dp); slider HSV dilipat di dalam bagian `Warna kustom` (default tertutup); satu tombol konfirmasi `Buat Proyek` + `Batal`.
- SettingsScreen: daftar menu vertikal berikon (Tampilan, Model AI, Preset Gaya, Font, Folder Ekspor, Script, Editor) di dalam satu kartu; tiap menu membuka halaman sendiri dan tombol kembali/`BackHandler` kembali ke daftar. `TopAppBar` satu baris judul (`Pengaturan` di daftar, nama bagian di halaman); kartu judul bagian (`SettingsPageHeader`) dihapus. Tema berupa daftar radio ringkas. Tombol memakai `CompactButton` (`Surface` + `minimumInteractiveComponentSize` bawaan, sudut `MaterialTheme.shapes.small` 8dp, lebar mengikuti isi): 32dp untuk `Unduh`/`Unduh Ulang`/`Tanpa preset`, 36dp untuk `Tes File Script`/`Buka Panduan`/`Impor`/`Ekspor`/`Salin Detail Kesalahan`, 40dp untuk `Tambah Font`/`Pilih Folder Output`/`Ganti Folder Output`/`Tambah`; area sentuh tetap 48dp. Label `Bawaan` hanya satu per baris preset; teks `Belum ada folder yang dipilih.` memakai `onSurfaceVariant`; teks kecil tidak memakai `primary`.
- Editor panel bawah: satu bingkai bersama `EditorBottomPanelFrame` untuk Text/Effect/Font/Style/Layers/Script. Gagang tarik penuh-lebar di atas (area sentuh 20dp, pil visual 36×4dp) mengubah tinggi panel; kepala satu baris ringkas (`titleSmall` + ikon aksi opsional + tombol ciutkan); tinggi default `35%` tinggi layar, bisa ditarik hingga `65%` (dibatasi `Dimens.editorPanelChromeReserve`), minimum `Dimens.editorPanelMinHeight`. Slot `mainAction` memaku aksi utama di dasar panel (selalu terlihat tanpa scroll) — panel Text (Tambah/Simpan Teks) memakai `PanelPrimaryActionButton` bergaya Settings (sudut 8dp, bukan pil).
- Editor panel Erase: sheet **wrap content** sendiri (bukan fraksi layar) dengan latar `surface`, sudut atas 16dp, padding samping 16dp, jarak antarbaris 12dp, padding bawah 32dp. Gagang di atas selalu terlihat dan ketuk untuk ciutkan/buka (tanpa baris judul/header). Empat alat sama lebar (56dp, `weight(1f)`, ikon di atas label 12sp): Kuas, Penghapus, Lasso, Wand; terpilih memakai latar `secondaryContainer` + ikon `primary` dan sudut 10dp, tidak terpilih tanpa latar/border. Baris ukuran/toleransi berisi label, slider `weight(1f)`, nilai, serta tombol balik seleksi dan bersihkan 44dp ber-contentDescription. Mode Wand menambah baris Perluas (0-30 px, diterapkan saat jari dilepas) dengan kotak warna 18dp + kode `#RRGGBB` bila ada `seedColor`. Baris bawah: segmented Telea/LaMa AI (latar `background`, sudut 10dp, terpilih `surfaceVariant`) di kiri dan tombol utama selebar isinya (tinggi 44dp, sudut 10dp, tanpa ikon; `Pilih area dulu` nonaktif `surfaceVariant`, `Hapus area` `primary`, `Memproses...` dengan spinner kecil) di kanan. Saat LaMa diunduh tampil teks `Mengunduh LaMa x%` + progress bar tipis di atas baris bawah. Kanvas tetap bergeser karena tinggi sheet mengubah `innerPadding` Scaffold sehingga `viewportH` berubah dan efek `visibilityShift` berjalan.
- Navigation: callback `onOpenEditor`, `onOpenProjects`, `onOpenFolder`, `onOpenSettings` tidak diubah.

## Decisions log

- 2026-12-31: Audit UI/UX selesai; laporan di `/public/LAPORAN-AUDIT-UIUX-MOCHITS.md`. FIX dibatasi ke HomeScreen dan CreateProjectDialog; EditorScreen tidak disentuh.
- 2026-12-31: One primary action di Home: `Buat Proyek Baru`; `Buka Proyek` dan `Impor Gambar` diturunkan menjadi outlined buttons sejajar. Semua label UI bahasa Indonesia sentence case lewat `strings.xml`.
- 2026-12-31: CreateProjectDialog dibuat scrollable; rasio kanvas 2x2 agar tidak terpotong di 360dp dan 1.3x font; palet cepat memakai `ColorUtils.defaultPresetColors` yang sudah ada (konsisten dengan editor) dalam grid 4 kolom dengan target 48dp.
- 2026-12-31: Token spacing/dimensi baru di `ui/theme/Spacing.kt`; `Theme.kt` tidak diubah agar layar lain tidak terdampak.
- 2026-12-31: Empty state Home memakai tinggi minimum (bukan tinggi tetap) dan teks Indonesia.
- 2027-01-01: Bottom bar Home diberi jarak 40dp di atas bilah navigasi sistem; tombol utama 46dp dan dua tombol sekunder 40dp secara visual, dengan area sentuh tetap 48dp (Material 3 `minimumInteractiveComponentSize`).
- 2027-01-01: Kartu empty state Home dibuat setinggi isinya (token `emptyStateMinHeight` dihapus) dan padding internal 16dp; preset rasio kanvas menjadi 4 chip dalam satu baris.
- 2027-01-01: Palet cepat CreateProjectDialog dirapatkan ke 5 kolom (jarak 4dp); slider HSV dipindah ke bagian `Warna kustom` yang dapat dibuka-tutup dan tertutup secara default. String baru `create_project_custom_color` ditambahkan ke `strings.xml`.
- 2027-01-01: SettingsScreen: 7 tab horizontal diganti daftar menu vertikal berikon sesuai fungsi; tiap bagian membuka halaman sendiri (state `rememberSaveable`) dengan tombol kembali ke daftar. Kartu judul bagian dihapus; judul `Pengaturan` satu baris. Tombol menjadi ringkas (sudut 8dp, tinggi visual 32-40dp, lebar mengikuti isi, area sentuh 48dp lewat `CompactButton`); tema menjadi daftar radio ringkas; duplikat label `Bawaan` dihapus; `Belum ada folder yang dipilih.` memakai `onSurfaceVariant`; semua teks Settings masuk `strings.xml` (prefix `settings_`) dan penanda centang teks diganti ikon `Check`. Token baru di `Spacing.kt`: `buttonCompact32/36/40`, `buttonBorder`, `progressStroke`, `progressIndicatorHeight`, `progressIndicatorSize`, `contentMaxWidth`.
- 2027-01-01: Panel bawah Editor disatukan lewat `EditorBottomPanelFrame` (gagang tarik + kepala satu baris tanpa keterangan + tinggi default 35% layar, bisa ditarik; kanvas bergeser agar teks terpilih tetap terlihat). Header lama per panel (judul + keterangan + tombol ciutkan 28dp) dihapus; isi panel tidak diubah. String panel masuk `strings.xml` (prefix `editor_panel_`); token baru di `Spacing.kt`: `editorPanelDefaultHeightFraction/MaxHeightFraction/ChromeReserve/MinHeight/Corner/Elevation/HandleTouchHeight/HandleWidth/HandleHeight/HeaderIcon`.
- 2027-01-01: Logo aplikasi diganti ke `mochits-logo.svg` baru. Ikon peluncur (`ic_launcher` + `ic_launcher_round`, 5 densitas) dan aset merek `drawable-nodpi/logo_mochits.png` di-render ulang dari SVG (latar transparan; mark lebar 1,29:1 ditata tengah, lebar 74% agar aman untuk mask bundar). Di situs dokumentasi (`MochiTs-Docs`), referensi `<img>` kini memakai SVG langsung dan `logo-mochits.png` lama dihapus.
- 2027-01-02: Perbaikan penyimpanan/histori editor (tanpa perubahan tampilan). (1) `ProjectRepository.saveProject` melempar ulang `CancellationException` (sebelumnya ditelan jadi `false`); `EditorViewModel.autoSave` kini hanya `delay` yang bisa dibatalkan, proses tulis di `NonCancellable` — jadi batal autoSave tak lagi memunculkan "gagal disimpan" dan `syncHistoryToDisk` tak terlewat. (2) `EditorViewModel.historyRevision` (naik saat undo/redo, bukan ketikan normal) dipakai `TextToolPanel` untuk reset `editSnapshotLayerId`/`spanSnapshotKey`, sehingga ketikan setelah undo/redo membuat titik undo baru + mengosongkan `redoStack`. (3) Bug "teks hilang keluar→masuk" **tidak terreproduksi** — test `testTypedTextPersistsAfterLeaveAndReenter` lulus (teks bertahan lewat flush + round-trip `layersJson`); tidak ada perubahan spekulatif, hanya test penjaga.
- 2027-01-02: Aksi utama panel bawah (Hapus Area di Erase, Tambah/Simpan Teks di Text) dipindah ke **footer yang menempel di dasar panel** lewat slot `mainAction` pada `EditorBottomPanelFrame` — selalu terlihat tanpa scroll, ikut tertutup saat panel diciutkan. Kepala panel dirapatkan (`editorPanelHandleTouchHeight` 28→20dp). Tombol memakai `PanelPrimaryActionButton` bergaya Settings (`Surface` + sudut `shapes.small` 8dp, bukan M3 Button pil; tinggi visual 40dp, `labelLarge` + ikon, state loading). String tombol masuk `strings.xml` (prefix `editor_panel_` eras/text).
- 2027-01-02: `EraseToolPanel` ditulis ulang dari nol sebagai sheet wrap-content (menggantikan pemakaian `EditorBottomPanelFrame` di panel Erase; panel lain tidak berubah). Dibuang dari panel ini: `SectionCard` (Alat Seleksi/Model/Strength), `FilterChip` alat, teks petunjuk, `OutlinedButton` Bersihkan/Invert, `OptionCycler` Model, scroll vertikal/horizontal, judul `Erase` + baris header, tombol utama pil di footer, serta teks/lingkaran warna lama. Komponen tersebut tetap ada untuk panel lain. Susunan baru: handle ketuk ciutkan/buka, 4 tombol alat 56dp, baris Ukuran/Toleransi dengan slider + 2 tombol ikon 44dp, baris Perluas (Wand) + swatch 18dp `#RRGGBB`, baris bawah segmented Telea/LaMa AI + tombol utama wrap-content 44dp, progress unduhan LaMa, padding bawah 32dp. Callback dan logika (rentang slider, Perluas pada `onValueChangeFinished`, syarat aktif `!isProcessing && !isDownloading && hasMask`) dipertahankan; token baru di `Spacing.kt` (`editorSheet*`) dan string baru di `strings.xml` (`editor_erase_*`; `editor_panel_erase_run/idle` disesuaikan teksnya).

## Known gaps

- Layar lain (EditorScreen, ProjectBrowserScreen) masih menyimpan temuan audit: hardcoded strings/colors, small touch targets, emoji/pictograph, dsb. — di luar cakupan task ini.
- EditorScreen kini memakai bingkai panel bawah bersama; temuan audit lain di EditorScreen (hardcoded string, lazy-in-scroll di panel Script, small touch target di isi panel) tetap ada dan di luar cakupan task ini.
- Kontras `primary` di atas `surface` (4.43:1) belum diperbaiki di `Theme.kt`; untuk sementara teks kecil memakai `onSurface`.
- Tampilan runtime belum diverifikasi (tidak ada emulator/screenshot); build & test hanya lewat GitHub Actions.
