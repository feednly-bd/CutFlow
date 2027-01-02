/// Projects and layers saved by older versions carry Bengali stock names.
/// They are shown in English from now on. (Written as \u escapes so the source
/// stays free of Bengali text; names the user typed themselves are untouched.)
const Map<String, String> _legacyNames = {
  '\u09B2\u09C7\u0996\u09BE': 'Text',
  '\u099B\u09AC\u09BF': 'Image',
  '\u09AE\u09BE\u09B0\u09CD\u099C': 'Merged',
  '\u09A8\u09A4\u09C1\u09A8 \u09AA\u09CD\u09B0\u099C\u09C7\u0995\u09CD\u099F': 'New Project',
  '\u0986\u09AF\u09BC\u09A4\u0995\u09CD\u09B7\u09C7\u09A4\u09CD\u09B0': 'Rectangle',
  '\u09AC\u09C3\u09A4\u09CD\u09A4': 'Circle',
  '\u09A4\u09CD\u09B0\u09BF\u09AD\u09C1\u099C': 'Triangle',
  '\u09A4\u09BE\u09B0\u09BE': 'Star',
  '\u09B0\u09AE\u09CD\u09AC\u09B8': 'Diamond',
  '\u09AA\u099E\u09CD\u099A\u09AD\u09C1\u099C': 'Pentagon',
  '\u09B7\u09A1\u09BC\u09AD\u09C1\u099C': 'Hexagon',
  '\u0985\u09B7\u09CD\u099F\u09AD\u09C1\u099C': 'Octagon',
  '\u09B8\u09AE\u0995\u09CB\u09A3\u09C0 \u09A4\u09CD\u09B0\u09BF\u09AD\u09C1\u099C': 'Right Triangle',
  '\u09B8\u09BE\u09AE\u09BE\u09A8\u09CD\u09A4\u09B0\u09BF\u0995': 'Parallelogram',
  '\u099F\u09CD\u09B0\u09CD\u09AF\u09BE\u09AA\u09BF\u099C\u09BF\u09AF\u09BC\u09BE\u09AE': 'Trapezoid',
  '\u09EA-\u0995\u09CB\u09A3 \u09A4\u09BE\u09B0\u09BE': '4-Point Star',
  '\u09EC-\u0995\u09CB\u09A3 \u09A4\u09BE\u09B0\u09BE': '6-Point Star',
  '\u09B9\u09BE\u09B0\u09CD\u099F': 'Heart',
  '\u09A4\u09C0\u09B0': 'Arrow',
  '\u09AA\u09CD\u09B2\u09BE\u09B8': 'Plus',
  '\u0985\u09B0\u09CD\u09A7\u09AC\u09C3\u09A4\u09CD\u09A4': 'Semicircle',
  '\u09B0\u09BF\u0982': 'Ring',
  '\u0985\u09B0\u09CD\u09A7\u099A\u09A8\u09CD\u09A6\u09CD\u09B0': 'Crescent',
  '\u09B6\u09C7\u09AD\u09B0\u09A8': 'Chevron',
  '\u0995\u09A5\u09BE\u09B0 \u09AC\u09BE\u09AC\u09B2': 'Speech Bubble',
  '\u09AE\u09C7\u0998': 'Cloud',
  '\u09AC\u09BF\u09A6\u09CD\u09AF\u09C1\u09CE': 'Lightning Bolt',
};

const String _legacyCopySuffix = ' (\u0995\u09AA\u09BF)';

/// English replacement for a stock Bengali [name] from an older save, or
/// [name] itself when it is not one (also handles the old " (copy)" suffix
/// and a numbered stock name such as "Image 2").
String modernizeLegacyName(String name) {
  final hit = _legacyNames[name];
  if (hit != null) return hit;
  if (name.endsWith(_legacyCopySuffix)) {
    return '${modernizeLegacyName(name.substring(0, name.length - _legacyCopySuffix.length))} (copy)';
  }
  final m = RegExp(r'^(.+?) (\d+)$').firstMatch(name);
  if (m != null) {
    final base = _legacyNames[m.group(1)!];
    if (base != null) return '$base ${m.group(2)}';
  }
  return name;
}
