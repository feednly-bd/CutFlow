# CutFlow canvas system

Single source of truth: `model/CanvasSpec.kt` (`EditorProject.canvasSpec`).

| Concept | Where | Rule |
|---|---|---|
| Original canvas (W x H px) | `EditorProject.customCanvasW/H` (preset fallback for old projects) | Saved with the project; never changed by screen size, rotation or export quality |
| Preview fit | `CanvasSpec.fitInto(availW, availH)` used by `PreviewCanvas` | Uniform scale-down so the whole canvas fits width AND height, centred, no stretch/overflow |
| Layout units in the stage | `CanvasSpec.REF_SHORT_SIDE_DP` | Canvas short side = 270 units on every device and in the export, so text/sticker/PIP sizes match |
| Transforms | `LayerTransform.offsetX/Y` | Fractions of the canvas (resolution independent) |
| Export size | `CanvasSpec.exportSize(shortSide)` | Same aspect ratio, even sizes, proportional caps |
| Fit / Fill | `project.fitModeFill` | Preview and export (`Presentation` layout) use the same rule; no `FillBounds` |
| First media | `EditorViewModel.addClips`, `HomeViewModel.createProjectFromUris` | Real rotation-corrected size, set once on an empty project, never over a manual choice |
