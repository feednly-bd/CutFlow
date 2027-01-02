/// A crop aspect-ratio preset (label + width/height).
///
/// The ONE preset list of the global crop system: the freeform crop editor
/// shows it, and nothing else may define its own ratio list. The order is the
/// order of the strip in the editor; the 2.35:1 (Facebook Cover) size is always LAST.
class CropRatio {
  const CropRatio(this.label, this.ratio);
  final String label;
  final double ratio;
}

const List<CropRatio> kCropRatios = [
  CropRatio('1:1', 1.0),
  CropRatio('16:9', 16 / 9),
  CropRatio('4:3', 4 / 3),
  CropRatio('3:2', 3 / 2),
  CropRatio('9:16', 9 / 16),
  CropRatio('3:4', 3 / 4),
  CropRatio('2:3', 2 / 3),
  CropRatio('4:6', 4 / 6),
  CropRatio('6:8', 6 / 8),
  CropRatio('2.35:1', 2.35), // Facebook Cover Photo
];
