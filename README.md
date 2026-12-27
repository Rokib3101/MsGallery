# Ms Gallery

A private, ad-free photo and video gallery for Android, written from scratch in Kotlin with Jetpack Compose.

## Open it

1. Android Studio (Ladybug 2024.2 or newer) → **File → Open** → select this `MsGallery` folder.
2. Let Gradle sync (it downloads Gradle 8.9 and the libraries automatically).
3. Press **Run** on a phone or emulator running Android 8.0 (API 26) or newer.

Command line: `./gradlew assembleDebug` (APK ends up in `app/build/outputs/apk/debug/`).

## Features

| Area | What it does |
|---|---|
| Browse | Home = folder grid with search (folder names) and sort (time, name, item count). Inside any folder, including **All media**: photos grouped by date, fast-scroll bar with a dot, search by file name, sort by date taken / last modified / name / size, adjustable columns |
| Organise | Select photos, then **Copy** or **Move** them via a grid of folders (cover photo + item count) or a new folder. **Rename** from the viewer's three-dot menu |
| Viewer | Swipe between items, pinch / double-tap zoom, video playback (ExoPlayer), details dialog with EXIF location |
| Editor | Rotate, flip, crop (**Adjacent** (a dragged corner moves its neighbouring corners), or **Free** four-corner crop with perspective fix; a magnifier follows the dragged corner), filters: Grayscale, **Magic Colour** and **Clean Shadow** (evens out shadows and page-edge shade) (CamScanner-style clean-scan look, with a strength slider) plus brightness / contrast / saturation, finger drawing, **Mark** tab (watermark text with transparent or coloured background, photo overlays; drag, pinch or slider to resize, rotate 0–359°), undo. Saves a **copy** in Pictures/Ms Gallery, named "Name 1", "Name 2", ... (a merged picture is named after the first photo of the merge, e.g. "IMG_A 1", then "IMG_A 2" for the next merge of the same photos) |
| Rename | Open a photo → ⋮ → Rename, or select one photo in a folder → ⋮ → Rename (extension is kept) |
| Delete | Settings → Deleting → "Delete without asking" (All files access) removes the Android pop-up; items still go to the recycle bin |
| Copy / move | If the folder already has that file name, the copy is named "Name 1", "Name 2", ... The folder list has a search bar. With "All files access" (Android 11+) a move goes straight to the chosen folder and the originals are removed with no pop-up; without it, Android asks you to confirm removing the originals. The first time in each app run, Ms Gallery offers to open the page where this access is granted |
| Layout | Photo viewer bottom bar: Edit, Move, Delete, ⋮ (Copy, Share, Details, Rename). Selection top bar: Move, Delete, ⋮ (Copy, Share, Rename, Merge, Select all) |
| Merge | Select 2+ photos in a folder → ⋮ → Merge photos: horizontal, vertical or grid, edge to edge with no border or gap. Saves a new picture |
| Camera link | Ms Gallery answers "view this picture" and "open gallery" requests, so the thumbnail in a camera app opens the photo just taken (swipe for others) |
| Picker | When a browser's upload button or another app asks for a photo or video, **Ms Gallery** appears in the chooser. It opens the same folder grid with cover photos, a *Search folders* bar, and inside a folder a *Search in <folder>* bar with sort and fast scroll. Tap a photo to return it, or, if the other app allows several, tick them and press **Done**. App lock and hidden albums are respected |
| File picker | Ms Gallery appears in Android's "Open from" list (browser uploads etc.): browse folders and pick photos / videos, read-only. Hidden albums are not offered; with App lock on nothing is offered |
| File names | Home screen ⋮ → Show/Hide file names (remembered; applies inside every folder) |
| Recycle bin | Android 11+: system trash with restore and delete-forever. Older Android: delete asks for confirmation and is permanent |
| Privacy | Strip GPS / camera / time EXIF from the copy you share, hide albums, fingerprint / face / PIN app lock |
| Look | Light, dark or system theme, dynamic colours (Android 12+) |
| Formats | JPEG, PNG, WebP, GIF (animated), SVG (view only), HEIC/AVIF where the device supports them, MP4 and other video the device can play |

No ads, no analytics, and the app declares **no INTERNET permission**.

## Project layout

```
app/src/main/java/com/msgallery/app/
  MainActivity.kt, MsGalleryApp.kt      entry point, Coil image loader (GIF + SVG + video thumbnails)
  PickerActivity.kt                     Ms Gallery as a picker for other apps (returns the chosen photos)
  data/   MediaRepository (MediaStore), SettingsStore (DataStore), BitmapOps (editing),
          ShareHelper (EXIF stripping), Models
  ui/     GalleryViewModel, EditorViewModel, AppRoot (permissions + navigation),
          BiometricHelper, theme/
  ui/screens/  Albums, MediaGrid, Viewer, Editor, Trash, Settings, Lock/Permission
```

## Notes

- Edits are always saved as a new JPEG; originals are never overwritten.
- Hidden albums are only removed from the app's views (they are not encrypted).
  The files stay where they are, so other gallery apps can still see them.
- The system recycle bin only shows items the OS lets this app see.
- UI strings are written inline for simplicity; move them into `strings.xml` if you want translations.

## Libraries (all Apache 2.0)

Jetpack Compose, AndroidX (Navigation, DataStore, Biometric, ExifInterface, Lifecycle), Coil, Media3 ExoPlayer.

This project is original code. It does not copy source, icons, strings or branding from any other app.
