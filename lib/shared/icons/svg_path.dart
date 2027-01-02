import 'dart:ui';

/// Reads the icon path data (SVG syntax, absolute `M L C Z` only - what build_icons.py emits).
final RegExp _token = RegExp(r'[MLCZ]|-?\d*\.?\d+');

final Map<String, Path> _cache = <String, Path>{};

/// Parses [d] once and returns the cached [Path] (callers must not modify it).
/// With [evenOdd] overlapping sub-paths cut holes (the fill rule of the icon library's shapes).
Path iconPathFor(String d, {bool evenOdd = false}) =>
    _cache.putIfAbsent(evenOdd ? 'eo:$d' : d, () => _parse(d, evenOdd));

Path _parse(String d, bool evenOdd) {
  final path = Path();
  if (evenOdd) path.fillType = PathFillType.evenOdd;
  final t = _token.allMatches(d).map((m) => m[0]!).toList(growable: false);
  var i = 0;
  double v() => double.parse(t[i++]);
  while (i < t.length) {
    switch (t[i++]) {
      case 'M':
        {
          final x = v(), y = v();
          path.moveTo(x, y);
        }
      case 'L':
        {
          final x = v(), y = v();
          path.lineTo(x, y);
        }
      case 'C':
        {
          final x1 = v(), y1 = v(), x2 = v(), y2 = v(), x = v(), y = v();
          path.cubicTo(x1, y1, x2, y2, x, y);
        }
      case 'Z':
        path.close();
    }
  }
  return path;
}
