import '../../core/services/export_service.dart';

/// A resolution choice: label + longest side in pixels.
class ExportSize {
  const ExportSize(this.label, this.longSide);
  final String label;
  final double longSide;
}

const List<ExportSize> kExportSizes = [
  ExportSize('HD', 1280.0),
  ExportSize('FHD', 1920.0),
  ExportSize('2K', 2560.0),
  ExportSize('4K', 3840.0),
];

/// User-chosen export options.
class ExportSettings {
  ExportFormat format = ExportFormat.png;
  double longSide = 3840.0;
  int quality = 90;
}
