import 'dart:math' as math;

/// THE Soft Round falloff: the only place that decides how strong a brush dab
/// is at a given distance from its centre. The brush engine, the live preview,
/// the cursor and the panel's curve all use it, so every dab follows the same
/// rule everywhere.
///
/// [r] = distance from the centre divided by the brush radius (0 = centre,
/// 1 = edge). [hardness] 0..1: the part of the radius that keeps 100 % effect
/// (0 = fully soft, 1 = hard edge). [feather] 0..1: how far the effect spreads
/// outwards (0 = compact soft edge, 1 = long, light tail).
///
///   centre            -> 100 %
///   inner area        -> fades slowly (cosine curve)
///   outer area        -> much lighter
///   edge (r >= 1)     -> exactly 0 %
double maskFalloff(double r, {required double hardness, required double feather}) {
  if (r <= 0) return 1;
  if (r >= 1) return 0;
  final h = hardness.clamp(0.0, 0.995).toDouble();
  if (r <= h) return 1;
  final t = (r - h) / (1 - h); // 0 at the end of the solid core .. 1 at the edge
  final a = 0.5 * (1 + math.cos(math.pi * t)); // smooth 1 -> 0
  final gamma = 1 - 0.6 * feather.clamp(0.0, 1.0).toDouble(); // < 1 spreads the effect
  return math.pow(a, gamma).toDouble().clamp(0.0, 1.0).toDouble();
}

/// Samples [maskFalloff] at [steps] + 1 evenly spaced radii (0..1).
List<double> maskFalloffSamples({required double hardness, required double feather, int steps = 24}) => [
      for (var i = 0; i <= steps; i++) maskFalloff(i / steps, hardness: hardness, feather: feather),
    ];
