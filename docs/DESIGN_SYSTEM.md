# AraVision design system

The dashboard exposes one primary scan action and four configurable shortcuts. Keep the source photo and file imports distinct. Library filters and sort controls live in the toolbar. Keep document state in Room and load page content only when a document action needs it.

The Settings root exposes theme and language. Scanner, models, storage, security, updates and licensing have their own destinations. Automatic scanning selects local capture for specialized modes or automatic shutter. An explicit local scanner always stays local. Enhanced capture depends on Play Services and falls back to CameraX on launch failure.

Use the bottom navigation on compact windows and a navigation rail at 600 dp width and 480 dp height or above. The camera owns its preview surface. Keep live overlays independent of recorded crop coordinates.

[Reference index](design-references/README.md)

## Color and type

Use MaterialTheme.colorScheme inside screens. AraTheme chooses the system scheme
by default and accepts an explicit dark preference.

| Role | Light | Dark |
| --- | --- | --- |
| background | #F4F6FA | #0D111C |
| surface | #FFFFFF | #171D2B |
| surfaceVariant | #EDF1F7 | #222A3A |
| primary | #315BE8 | #8298FF |
| onSurface | #101828 | #F4F6FC |
| onSurfaceVariant, outline | #515E75 | #A6B0C3 |
| outlineVariant | #DCE3ED | #343E52 |
| primaryContainer | #E4EAFF | #24335A |
| onPrimaryContainer | #2445B5 | #B3C1FF |
| error | #B42318 | #FFB4AB |

Use outlineVariant for decorative edges only. Indigo #6366F1, violet #8B5CF6,
cyan #38BDF8, success #16A34A, warning #F59E0B and error #DC2626 are accents.
Pair status with text and an icon. Use semantic foregrounds for text, including errors.
Target 4.5:1 for normal text and 3:1 for large text and meaningful indicators.

Inter serves English and IBM Plex Sans Arabic serves Arabic, with Android fallback
for missing glyphs. Bundled Google Fonts are distributed under SIL OFL 1.1.
See app/src/main/res/raw/inter_ofl.txt and ibmplexsansarabic_ofl.txt.
Use displaySmall for occasional 30sp titles, headlineSmall for 24sp screens,
titleMedium for 18sp sections, bodyLarge/Medium for 16/14sp text, labelLarge
for 15sp actions, bodySmall for 13sp metadata and labelSmall for 12sp captions.
Keep system scaling enabled. Use content direction for mixed filenames.

## Layout and interaction

Ara supplies 4/8/12/16/20/24/32/40dp spacing and small, field, card, panel,
sheet and capsule radii of 8/12/16/20/24/32dp. Use 16dp margins, 12dp gaps,
24dp vector icons, 48dp minimum targets and a 56dp scan control.
Reserve space in the layout for navigation. Use the rail at 600dp and above
when height allows. Compact navigation hides labels at large font scales
and retains localized descriptions. Compose places start/end in reading order.
Apply safe drawing and IME insets once using consumed insets. Keep thumbnail
and camera geometry independent of RTL. Supply localized strings from the host.

AraGlassSurface uses a 1dp highlight, 0 or 4dp shadow and a near-opaque tint.
An optional aligned static backdrop can be blurred at 12dp on API 31+.
Older and low-RAM devices get opaque surfaces. Never pass preview frames,
scrolling lists or an entire screen into the blur slot. Use one layer per panel.
Press feedback runs for 120ms, selection for 180ms and progress for 240ms.
Use Material sheet, ripple and busy indicator motion with system animation scale.
Compose busy indicators only while work is pending.

## Components

- AraPrimaryButton, AraSecondaryButton, AraIconButton and AraFloatingActionButton
  take callbacks. Disable duplicate submissions with loading or enabled.
- AraActionCard and AraFolderCard fit equal weighted columns. AraToolCard works
  in adaptive grids. AraDocumentCard takes an existing thumbnail renderer.
- AraSearchField, AraFilterChip and AraSegmentedControl are caller-controlled.
- AraTopBar and AraSectionHeader accept actions. AraDialog and AraBottomSheet
  keep dismissal and confirmation under host control.
- AraEmptyState, AraLoadingState, AraErrorState and AraProgressIndicator
  separate empty, pending, retryable and determinate states.
- AraScannerControls and AraEditorToolbar group controls outside image layers.

```kotlin
AraTheme {
    Column {
        AraSearchField(query, searchLabel) { query = it }
        AraDocumentCard(name, metadata, thumbnail = { DocumentPreview() }) { open() }
        AraPrimaryButton(saveLabel, loading = saving) { save() }
    }
}
```

```kotlin
if (wide) {
    AraNavigationRail(current, localizedLabel, scanLabel, onScan, onSelect)
} else {
    AraFloatingNavigation(current, localizedLabel, scanLabel, onScan, onSelect)
}
```

The debug-only AraShowcase accepts independent arabic, dark and expanded flags.
AraDesignTest covers contrast, compact scaled navigation and expanded interactions.
RuntimeNavigationTest captures design-en-light.png and design-ar-dark.png in
the Android M2 runtime-evidence artifact. These samples are independent of
production routes and use synthetic document metadata.

## Emulator review

[Android M2 run 50230638417](https://github.com/tahadeab-ai/aravision-ai/actions/runs/50230638417)
captured the English light and Arabic dark galleries on API 31. Both show equal
action columns, a compact search field and the central scan control from the
162410, 162420 and 162431 patterns. The four destinations reverse in Arabic,
while the scan icon and PDF tile retain their orientation. The gallery stacks
independent state examples in a scrollable area. Scroll to see the entire retry
control. The expanded rail was exercised in a unit test, without a tablet screenshot.
