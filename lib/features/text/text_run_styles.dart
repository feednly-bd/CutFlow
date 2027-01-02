import 'dart:convert';
import '../../core/models/editor_element_model.dart';

int _clampInt(int v, int lo, int hi) => v < lo ? lo : (v > hi ? hi : v);

/// The own look of one stretch of a text layer (a word or a few letters picked
/// on the canvas). Every field is optional: `null` = "same as the layer".
///
/// [start] is inclusive, [end] exclusive; both are UTF-16 indexes into
/// `EditorElement.text`. (The colour of a stretch lives in `TextRuns`.)
class TextRunStyle {
  const TextRunStyle(
    this.start,
    this.end, {
    this.font,
    this.bold,
    this.italic,
    this.underline,
    this.size,
    this.spacing,
    this.alpha,
    this.tex,
  });

  final int start;
  final int end;

  /// Font family (`'default'`, `'serif'`, an uploaded font ...).
  final String? font;
  final bool? bold, italic, underline;

  /// Font size of these letters (canvas units).
  final double? size;

  /// Letter spacing of these letters.
  final double? spacing;

  /// Opacity of these letters, 0..1.
  final double? alpha;

  /// Texture of these letters: a texture map (`TextureSpec.toJson()`), `false`
  /// = "no texture here even if the layer has one", `null` = as the layer.
  final Object? tex;

  /// true when no field is set (such a run is dropped).
  bool get isEmpty =>
      font == null &&
      bold == null &&
      italic == null &&
      underline == null &&
      size == null &&
      spacing == null &&
      alpha == null &&
      tex == null;

  /// The texture map of these letters, or null (none / as the layer).
  Map<String, dynamic>? get texMap {
    final t = tex;
    return t is Map ? Map<String, dynamic>.from(t) : null;
  }

  TextRunStyle slice(int s, int en) => TextRunStyle(s, en,
      font: font,
      bold: bold,
      italic: italic,
      underline: underline,
      size: size,
      spacing: spacing,
      alpha: alpha,
      tex: tex);

  /// This run with every field that [o] sets replaced by [o]'s value.
  TextRunStyle merge(TextRunStyle o, {int? start, int? end}) => TextRunStyle(
        start ?? this.start,
        end ?? this.end,
        font: o.font ?? font,
        bold: o.bold ?? bold,
        italic: o.italic ?? italic,
        underline: o.underline ?? underline,
        size: o.size ?? size,
        spacing: o.spacing ?? spacing,
        alpha: o.alpha ?? alpha,
        tex: o.tex ?? tex,
      );

  /// This run without the named fields ('font', 'bold', 'italic', 'underline',
  /// 'size', 'spacing', 'alpha', 'tex').
  TextRunStyle without(Set<String> f) => TextRunStyle(start, end,
      font: f.contains('font') ? null : font,
      bold: f.contains('bold') ? null : bold,
      italic: f.contains('italic') ? null : italic,
      underline: f.contains('underline') ? null : underline,
      size: f.contains('size') ? null : size,
      spacing: f.contains('spacing') ? null : spacing,
      alpha: f.contains('alpha') ? null : alpha,
      tex: f.contains('tex') ? null : tex);

  /// Same look (positions ignored).
  bool sameLook(TextRunStyle o) =>
      font == o.font &&
      bold == o.bold &&
      italic == o.italic &&
      underline == o.underline &&
      size == o.size &&
      spacing == o.spacing &&
      alpha == o.alpha &&
      jsonEncode(tex) == jsonEncode(o.tex);

  Map<String, dynamic> toJson() => {
        's': start,
        'e': end,
        if (font != null) 'f': font,
        if (bold != null) 'b': bold,
        if (italic != null) 'i': italic,
        if (underline != null) 'u': underline,
        if (size != null) 'z': size,
        if (spacing != null) 'l': spacing,
        if (alpha != null) 'a': alpha,
        if (tex != null) 't': tex,
      };
}

/// Per-letter / per-word styles of a text layer: font, bold / italic /
/// underline, size, letter spacing, opacity and texture.
///
/// Stored in `EditorElement.ext['text_styles']` (JSON only), so Undo / Redo,
/// Duplicate, auto-save and Export keep them, and old projects (no key) load
/// and look exactly as before. Letters that are in no run use the layer's
/// own settings.
class TextRunStyles {
  TextRunStyles._();

  static const String key = 'text_styles';

  /// The valid, sorted, non-overlapping runs of [e] (empty = none).
  static List<TextRunStyle> read(EditorElement e) {
    final raw = e.ext[key];
    if (raw is! List) return const <TextRunStyle>[];
    final len = e.text.length;
    final out = <TextRunStyle>[];
    for (final r in raw) {
      if (r is! Map) continue;
      final a = r['s'], b = r['e'];
      if (a is! num || b is! num) continue;
      final s = _clampInt(a.toInt(), 0, len);
      final en = _clampInt(b.toInt(), 0, len);
      if (en <= s) continue;
      final t = r['t'];
      final run = TextRunStyle(
        s,
        en,
        font: r['f'] is String ? r['f'] as String : null,
        bold: r['b'] is bool ? r['b'] as bool : null,
        italic: r['i'] is bool ? r['i'] as bool : null,
        underline: r['u'] is bool ? r['u'] as bool : null,
        size: r['z'] is num ? (r['z'] as num).toDouble() : null,
        spacing: r['l'] is num ? (r['l'] as num).toDouble() : null,
        alpha: r['a'] is num ? ((r['a'] as num).toDouble()).clamp(0.0, 1.0).toDouble() : null,
        tex: t is Map ? Map<String, dynamic>.from(t) : (t == false ? false : null),
      );
      if (!run.isEmpty) out.add(run);
    }
    out.sort((x, y) => x.start.compareTo(y.start));
    return out;
  }

  /// Stores [runs]: sorted, empty ones dropped, touching runs with the same
  /// look merged. An empty result removes the key (nothing is saved).
  static void write(EditorElement e, List<TextRunStyle> runs) {
    final sorted = runs.where((r) => r.end > r.start && !r.isEmpty).toList()
      ..sort((x, y) => x.start.compareTo(y.start));
    final merged = <TextRunStyle>[];
    for (final r in sorted) {
      if (merged.isNotEmpty && merged.last.end == r.start && merged.last.sameLook(r)) {
        final l = merged.removeLast();
        merged.add(l.slice(l.start, r.end));
      } else {
        merged.add(r);
      }
    }
    if (merged.isEmpty) {
      e.ext.remove(key);
    } else {
      e.ext[key] = [for (final r in merged) r.toJson()];
    }
  }

  static bool hasAny(EditorElement e) => read(e).isNotEmpty;

  /// Removes every per-letter style (the whole text uses the layer's settings).
  static void clear(EditorElement e) => e.ext.remove(key);

  /// The style of letter [index], or null when it has none.
  static TextRunStyle? styleAt(EditorElement e, int index) {
    for (final r in read(e)) {
      if (index >= r.start && index < r.end) return r;
    }
    return null;
  }

  /// Gives the letters [start, end) the fields that [patch] sets; what the
  /// stretch had before keeps every field [patch] leaves null, and the rest of
  /// the text is untouched.
  static void apply(EditorElement e, int start, int end, TextRunStyle patch) {
    final len = e.text.length;
    final s = _clampInt(start, 0, len);
    final en = _clampInt(end, 0, len);
    if (en <= s || patch.isEmpty) return;
    final old = read(e);
    final out = <TextRunStyle>[];
    final cuts = <int>{s, en};
    for (final r in old) {
      if (r.end <= s || r.start >= en) {
        out.add(r);
        continue;
      }
      if (r.start < s) out.add(r.slice(r.start, s));
      if (r.end > en) out.add(r.slice(en, r.end));
      if (r.start > s) cuts.add(r.start);
      if (r.end < en) cuts.add(r.end);
    }
    final points = cuts.toList()..sort();
    for (var i = 0; i + 1 < points.length; i++) {
      final a = points[i], b = points[i + 1];
      TextRunStyle? existing;
      for (final r in old) {
        if (a >= r.start && a < r.end) existing = r;
      }
      out.add((existing ?? TextRunStyle(a, b)).merge(patch, start: a, end: b));
    }
    write(e, out);
  }

  /// Takes the named fields away from every run (the whole layer now decides
  /// them again). Runs left without any field disappear.
  static void unset(EditorElement e, Set<String> fields) {
    final runs = read(e);
    if (runs.isEmpty || fields.isEmpty) return;
    write(e, [for (final r in runs) r.without(fields)]);
  }

  /// Copy of the stored runs (for putting things back exactly).
  static List<Map<String, dynamic>>? snapshot(EditorElement e) {
    final raw = e.ext[key];
    if (raw is! List) return null;
    return (jsonDecode(jsonEncode(raw)) as List).map((m) => Map<String, dynamic>.from(m as Map)).toList();
  }

  static void restore(EditorElement e, List<Map<String, dynamic>>? snap) {
    if (snap == null || snap.isEmpty) {
      e.ext.remove(key);
    } else {
      e.ext[key] = (jsonDecode(jsonEncode(snap)) as List);
    }
  }

  /// Keeps the styles on the right letters when the text changes from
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
    while (s < maxS &&
        oldText.codeUnitAt(oldText.length - 1 - s) == newText.codeUnitAt(newText.length - 1 - s)) {
      s++;
    }
    final oldEnd = oldText.length - s;
    final delta = newText.length - oldText.length;
    final pureInsert = oldEnd == p;
    final out = <TextRunStyle>[];
    for (final r in runs) {
      if (r.end <= p) {
        out.add(r);
      } else if (r.start >= oldEnd) {
        out.add(r.slice(r.start + delta, r.end + delta));
      } else if (pureInsert && r.start < p && r.end > p) {
        out.add(r.slice(r.start, r.end + delta)); // typed INSIDE a styled stretch
      } else {
        if (r.start < p) out.add(r.slice(r.start, p));
        if (r.end > oldEnd) out.add(r.slice(oldEnd + delta, r.end + delta));
      }
    }
    write(e, out);
  }
}
