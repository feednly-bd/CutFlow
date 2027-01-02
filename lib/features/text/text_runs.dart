import '../../core/models/editor_element_model.dart';

/// One stretch of a text layer that has its OWN colour (a word or a few
/// letters picked with a long press). [start] is inclusive, [end] exclusive;
/// both are UTF-16 indexes into `EditorElement.text`.
class TextRun {
  const TextRun(this.start, this.end, this.color);
  final int start;
  final int end;

  /// ARGB colour.
  final int color;
}

int _clampInt(int v, int lo, int hi) => v < lo ? lo : (v > hi ? hi : v);

/// Per-letter / per-word colours of a text layer.
///
/// Stored in `EditorElement.ext['text_runs']` as `[[start, end, color], ...]`
/// (JSON only), so Undo / Redo, Duplicate, auto-save and Export keep them and
/// old projects (no key) load and look exactly as before. Letters that are in
/// no run use the layer's normal colour / gradient.
class TextRuns {
  TextRuns._();

  static const String key = 'text_runs';

  /// The valid, sorted, non-overlapping runs of [e] (empty = none).
  static List<TextRun> read(EditorElement e) {
    final raw = e.ext[key];
    if (raw is! List) return const <TextRun>[];
    final len = e.text.length;
    final out = <TextRun>[];
    for (final r in raw) {
      if (r is! List || r.length < 3) continue;
      final a = r[0], b = r[1], c = r[2];
      if (a is! num || b is! num || c is! num) continue;
      final s = _clampInt(a.toInt(), 0, len);
      final en = _clampInt(b.toInt(), 0, len);
      if (en > s) out.add(TextRun(s, en, c.toInt()));
    }
    out.sort((x, y) => x.start.compareTo(y.start));
    return out;
  }

  /// Stores [runs]: sorted, empty ones dropped, touching runs of the same
  /// colour merged. An empty result removes the key (nothing is saved).
  static void write(EditorElement e, List<TextRun> runs) {
    final sorted = runs.where((r) => r.end > r.start).toList()
      ..sort((x, y) => x.start.compareTo(y.start));
    final merged = <TextRun>[];
    for (final r in sorted) {
      if (merged.isNotEmpty && merged.last.end == r.start && merged.last.color == r.color) {
        final l = merged.removeLast();
        merged.add(TextRun(l.start, r.end, r.color));
      } else {
        merged.add(r);
      }
    }
    if (merged.isEmpty) {
      e.ext.remove(key);
    } else {
      e.ext[key] = [
        for (final r in merged) [r.start, r.end, r.color]
      ];
    }
  }

  static bool hasAny(EditorElement e) => read(e).isNotEmpty;

  /// Removes every per-letter colour (the whole text uses the layer colour).
  static void clear(EditorElement e) => e.ext.remove(key);

  /// Colours the letters [start, end) with [color]; what was there before in
  /// that stretch is replaced, the rest is untouched.
  static void setColor(EditorElement e, int start, int end, int color) {
    final len = e.text.length;
    final s = _clampInt(start, 0, len);
    final en = _clampInt(end, 0, len);
    if (en <= s) return;
    final out = <TextRun>[];
    for (final r in read(e)) {
      if (r.end <= s || r.start >= en) {
        out.add(r);
        continue;
      }
      if (r.start < s) out.add(TextRun(r.start, s, r.color));
      if (r.end > en) out.add(TextRun(en, r.end, r.color));
    }
    out.add(TextRun(s, en, color));
    write(e, out);
  }

  /// Colour of letter [index]: its run's colour, or the layer colour.
  static int colorAt(EditorElement e, int index) {
    for (final r in read(e)) {
      if (index >= r.start && index < r.end) return r.color;
    }
    return e.color;
  }

  /// The one colour that covers all of [start, end), or the layer colour when
  /// the stretch has several colours (used to show the current swatch).
  static int uniformColor(EditorElement e, int start, int end) {
    final runs = read(e);
    int colorOf(int i) {
      for (final r in runs) {
        if (i >= r.start && i < r.end) return r.color;
      }
      return e.color;
    }

    if (end <= start) return e.color;
    final first = colorOf(start);
    for (var i = start + 1; i < end; i++) {
      if (colorOf(i) != first) return e.color;
    }
    return first;
  }

  /// Copy of the stored runs (for "Close" = put things back exactly).
  static List<List<int>>? snapshot(EditorElement e) {
    final raw = e.ext[key];
    if (raw is! List) return null;
    return [
      for (final r in raw)
        if (r is List && r.length >= 3) [for (final v in r) (v as num).toInt()]
    ];
  }

  static void restore(EditorElement e, List<List<int>>? snap) {
    if (snap == null || snap.isEmpty) {
      e.ext.remove(key);
    } else {
      e.ext[key] = [
        for (final r in snap) [for (final v in r) v]
      ];
    }
  }

  /// Keeps the runs on the right letters when the text changes from [oldText]
  /// to [newText]. Call BEFORE `e.text` is replaced (the runs are read with the
  /// old text). Typing inside a coloured stretch keeps its colour; new letters
  /// elsewhere use the layer colour.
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
    while (s < maxS &&
        oldText.codeUnitAt(oldText.length - 1 - s) == newText.codeUnitAt(newText.length - 1 - s)) {
      s++;
    }
    final oldEnd = oldText.length - s; // end of the changed part (old text)
    final delta = newText.length - oldText.length;
    final pureInsert = oldEnd == p;
    final out = <TextRun>[];
    for (final r in runs) {
      if (r.end <= p) {
        out.add(r);
      } else if (r.start >= oldEnd) {
        out.add(TextRun(r.start + delta, r.end + delta, r.color));
      } else if (pureInsert && r.start < p && r.end > p) {
        // typed INSIDE a coloured stretch: the new letters keep that colour
        out.add(TextRun(r.start, r.end + delta, r.color));
      } else {
        if (r.start < p) out.add(TextRun(r.start, p, r.color));
        if (r.end > oldEnd) out.add(TextRun(oldEnd + delta, r.end + delta, r.color));
      }
    }
    write(e, out);
  }
}
