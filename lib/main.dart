import 'package:flutter/material.dart';
import 'app/app.dart';
import 'core/services/app_settings.dart';
import 'core/services/font_service.dart';
import 'core/services/noise_render.dart';
import 'features/editor/feature_registry.dart';
import 'features/filters/adjust_shader.dart';

Future<void> main() async {
  WidgetsFlutterBinding.ensureInitialized();
  await AppSettings.instance.load();
  await FontService.instance.load(); // My Fonts must be ready before text is drawn
  await NoiseTiles.instance.load(); // Noise effect pictures must be ready before anything is drawn
  await loadAdjustShader(); // filters must be ready before anything is drawn
  FeatureRegistry.registerAll();
  runApp(const PixelorApp());
}
