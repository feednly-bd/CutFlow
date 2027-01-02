import 'dart:convert';
import '../../core/models/editor_element_model.dart';
import 'text_bg_styles.dart';

/// One stretch of a text layer that has its OWN background (a word or a few
/// letters picked with a long press while the Background option is open).
/// [start] is inclusive, [end] exclusive; both are UTF-16 indexes into
/// `EditorElement.text`.
class TextBgRun {
  const TextBgRun(this.start, this.end, this.color, this.style);
  final int start;
  final int end;

  /// ARGB colour of the background.
  final int color;

  /// Style id (see `kTextBgStyles`); `'solid'` = a plain rounded box.
  final String style;
}

int _clampInt(int v, int lo, int hi) => v < lo ? lo : (v > hi ? hi : v);

/// Per-letter / per-word backgrounds of a text layer.
///
/// Stored in `EditorElement.ext['text_bgs']` as `[[start, end, color, style], ...]`
/// (JSON only), so Undo / Redo, Duplicate, auto-save and Export keep them and
/// old projects (no key) load and look exactly as before. The background of
/// the whole text box (`bgColor`) is a separate thing and is never touched by
/// these runs: a background on some letters never reaches other letters or
/// the box of the whole text.
class TextBgRuns {
  TextBgRuns._();

  static const String key = 'text_bgs';

  /// The valid, sorted, non-overlapping runs of [e] (empty = none).
  static List<TextBgRun> read(EditorElement e) {
    final raw = e.ext[key];
    if (raw is! List) return const <TextBgRun>[];
    final len = e.text.length;
    final out = <TextBgRun>[];
    for (final r in raw) {
      if (r is! List || r.length < 4) continue;
      final a = r[0], b = r[1], c = r[2], st = r[3];
      if (a is! num || b is! num || c is! num || st is! String) continue;
      final s = _clampInt(a.toInt(), 0, len);
      final en = _clampInt(b.toInt(), 0, len);
      if (en > s && c.toInt() != 0) out.add(TextBgRun(s, en, c.toInt(), st));
    }
    out.sort((x, y) => x.start.compareTo(y.start));
    return out;
  }

  /// Stores [runs]: sorted, empty ones dropped, touching runs with the same
  /// look merged. An empty result removes the key (nothing is saved).
  static void write(EditorElement e, List<TextBgRun> runs) {
    final sorted = runs.where((r) => r.end > r.start && r.color != 0).toList()
      ..sort((x, y) => x.start.compareTo(y.start));
    final merged = <TextBgRun>[];
    for (final r in sorted) {
      if (merged.isNotEmpty &&
          merged.last.end == r.start &&
          merged.last.color == r.color &&
          merged.last.style == r.style) {
        final l = merged.removeLast();
        merged.add(TextBgRun(l.start, r.end, r.color, r.style));
      } else {
        merged.add(r);
      }
    }
    if (merged.isEmpty) {
      e.ext.remove(key);
    } else {
      e.ext[key] = [
        for (final r in merged) [r.start, r.end, r.color, r.style]
      ];
    }
  }

  static bool hasAny(EditorElement e) => read(e).isNotEmpty;

  /// Removes every per-letter background.
  static void clear(EditorElement e) => e.ext.remove(key);

  /// Gives the letters [start, end) a background. A null [color] / [style]
  /// keeps what that stretch had before (or the default colour / the plain
  /// box for letters that had none). `color: 0` removes the background of
  /// those letters. The rest of the text is untouched.
  static void setRange(EditorElement e, int start, int end, {int? color, String? style}) {
    final len = e.text.length;
    final s = _clampInt(start, 0, len);
    final en = _clampInt(end, 0, len);
    if (en <= s) return;
    final old = read(e);
    final out = <TextBgRun>[];
    final cuts = <int>{s, en};
    for (final r in old) {
      if (r.end <= s || r.start >= en) {
        out.add(r);
        continue;
      }
      if (r.start < s) out.add(TextBgRun(r.start, s, r.color, r.style));
      if (r.end > en) out.add(TextBgRun(en, r.end, r.color, r.style));
      if (r.start > s) cuts.add(r.start);
      if (r.end < en) cuts.add(r.end);
    }
    if (color != 0) {
      final pts = cuts.toList()..sort();
      for (var i = 0; i + 1 < pts.length; i++) {
        final a = pts[i], b = pts[i + 1];
        TextBgRun? existing;
        for (final r in old) {
          if (a >= r.start && a < r.end) existing = r;
        }
        out.add(TextBgRun(a, b, color ?? existing?.color ?? kDefaultTextBgColor, style ?? existing?.style ?? kBgSolid));
      }
    }
    write(e, out);
  }

  /// The background run at letter [index], or null.
  static TextBgRun? runAt(EditorElement e, int index) {
    for (final r in read(e)) {
      if (index >= r.start && index < r.end) return r;
    }
    return null;
  }

  /// The look shared by all of [start, end): its colour (0 = no background /
  /// letters differ) and style (null = none / letters differ).
  static ({int color, String? style}) uniform(EditorElement e, int start, int end) {
    if (end <= start) return (color: 0, style: null);
    final first = runAt(e, start);
    if (first == null) return (color: 0, style: null);
    for (var i = start + 1; i < end; i++) {
      final r = runAt(e, i);
      if (r == null || r.color != first.color || r.style != first.style) {
        return (color: first.color, style: first.style);
      }
    }
    return (color: first.color, style: first.style);
  }

  /// Copy of the stored runs (for "Close" = put things back exactly).
  static List<List<Object>>? snapshot(EditorElement e) {
    final raw = e.ext[key];
    if (raw is! List) return null;
    return (jsonDecode(jsonEncode(raw)) as List).map((r) => List<Object>.from(r as List)).toList();
  }

  static void restore(EditorElement e, List<List<Object>>? snap) {
    if (snap == null || snap.isEmpty) {
      e.ext.remove(key);
    } else {
      e.ext[key] = (jsonDecode(jsonEncode(snap)) as List);
    }
  }

  /// Keeps the backgrounds on the right letters when the text changes from
  /// [oldText] to [newText]. Call BEFORE `e.text` is replaced.
  static void adaptToEdit(EditorElement e, String oldText, String newText) {
    final runs = read(e);
    if (runs.isEmpty || oldText == newText) return;
    var p = 0;
    final maxP = oldText.length < newText.length ? oldText.length : newText.length;
    while (p < maxP && oldText.codeUnitAt(p) == newText.codeUnitAt(p)) {
      p++;
    }
    var s = 0;
    final maxS = maxP - p;
    while (s < maxS && oldText.codeUnitAt(oldText.length - 1 - s) == newText.codeUnitAt(newText.length - 1 - s)) {
      s++;
    }
    final oldEnd = oldText.length - s;
    final delta = newText.length - oldText.length;
    final pureInsert = oldEnd == p;
    final out = <TextBgRun>[];
    for (final r in runs) {
      if (r.end <= p) {
        out.add(r);
      } else if (r.start >= oldEnd) {
        out.add(TextBgRun(r.start + delta, r.end + delta, r.color, r.style));
      } else if (pureInsert && r.start < p && r.end > p) {
        out.add(TextBgRun(r.start, r.end + delta, r.color, r.style));
      } else {
        if (r.start < p) out.add(TextBgRun(r.start, p, r.color, r.style));
        if (r.end > oldEnd) out.add(TextBgRun(oldEnd + delta, r.end + delta, r.color, r.style));
      }
    }
    write(e, out);
  }
}
