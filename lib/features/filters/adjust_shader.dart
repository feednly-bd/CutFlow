import 'dart:ui' as ui;
import 'filter_model.dart';

/// The CutFlow Adjust shader (shaders/adjust.frag), shared by picture layers
/// and the photo background.
ui.FragmentProgram? _program;
Future<void>? _loading;

/// Loads the shader once. `main()` awaits it, so the very first frame and every
/// export are already drawn with the filter.
Future<void> loadAdjustShader() => _loading ??= () async {
      try {
        _program = await ui.FragmentProgram.fromAsset('shaders/adjust.frag');
      } catch (e) {
        _loading = null; // try again next time
        // ignore: avoid_print
        print('Adjust shader failed to load: $e');
      }
    }();

/// A shader that draws the [src] part of [img] into [dst] with [params]
/// applied, or null when [params] is neutral (or the shader is not loaded).
ui.FragmentShader? adjustShader(
    AdjustParams params, ui.Image img, ui.Rect src, ui.Rect dst) {
  if (params.isNeutral) return null;
  final program = _program;
  if (program == null) {
    loadAdjustShader();
    return null;
  }
  final e = params.effective();
  const k = 0.01;
  final shader = program.fragmentShader();
  // Same order as the uniforms in adjust.frag.
  final u = <double>[
    e.exposure * k, e.brilliance * k, e.highlights * k, e.shadows * k, // uA
    e.contrast * k, e.brightness * k, e.blackPoint * k, e.saturation * k, // uB
    e.vibrance * k, e.warmth * k, e.tint * k, e.vignette * k, // uC
    e.sharpness * k, e.definition * k, e.noiseReduction * k, 0, // uD
    dst.width, dst.height, // uRes
    dst.left, dst.top, dst.width, dst.height, // uDst
    src.left, src.top, src.width, src.height, // uSrc
    img.width.toDouble(), img.height.toDouble(), // uTexSize
  ];
  for (var i = 0; i < u.length; i++) {
    shader.setFloat(i, u[i]);
  }
  shader.setImageSampler(0, img);
  return shader;
}
