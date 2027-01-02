import 'dart:convert';
import 'package:flutter/material.dart';
import '../../core/interfaces/editor_host.dart';
import '../../core/interfaces/element_resolver.dart';
import '../../core/models/editor_element_model.dart';
import '../../core/models/project_model.dart';
import '../../core/utils/snap_guides.dart';
import '../../shared/texture/texture_spec.dart';
import '../../shared/widgets/property_slider.dart';
import 'text_run_styles.dart';
import 'text_selection.dart';

/// Lets EVERY letter option (Texture, Opacity, Font, Style, Size, Spacing)
/// work on the letters picked on the canvas, without each option knowing
/// about letters.
///
/// The option is built for a COPY of the layer ("proxy") that shows the look
/// of the picked letters (their own settings, else the layer's). The option
/// edits the copy exactly as it would edit a layer; every `changed()` it
/// reports goes through a [_RangeHost] that finds what differs from before and
/// writes it into `TextRunStyles` for just those letters. Nothing else changes.
class TextRangeScope {
  TextRangeScope._(this.real, this.range, this.proxy, this._base);

  /// The real layer.
  final EditorElement real;

  /// The picked letters.
  final TextRange range;

  /// Copy of the layer showing the look of the picked letters.
  final EditorElement proxy;

  _Look _base;

  /// The scope of [e] when some of its letters are picked, else null.
  static TextRangeScope? of(EditorElement e) {
    final r = TextLetterSelection.instance.rangeFor(e);
    if (r == null) return null;
    final p = EditorElement.fromJson(e.toJson());
    final st = TextRunStyles.styleAt(e, r.start);
    p.font = st?.font ?? e.font;
    p.bold = st?.bold ?? e.bold;
    p.italic = st?.italic ?? e.italic;
    p.underline = st?.underline ?? e.underline;
    p.fontSize = st?.size ?? e.fontSize;
    p.letterSpacing = st?.spacing ?? e.letterSpacing;
    p.opacity = st?.alpha ?? 1.0;
    final tx = st?.tex;
    if (tx is Map) {
      p.ext[TextureSpec.key] = Map<String, dynamic>.from(tx);
    } else if (tx == false) {
      p.ext.remove(TextureSpec.key);
    }
    return TextRangeScope._(e, r, p, _Look.of(p));
  }

  /// For an option that edits the WHOLE layer while some letters carry their
  /// own style: the host to build it with, so that what the option changes
  /// (font, style, size, spacing, texture) also takes that field away from the
  /// letters ("all text" really is all text). Null when no letter has a style.
  static EditorHost? wholeHost(EditorHost host, EditorElement e) =>
      TextRunStyles.hasAny(e) ? _WholeHost(host, e) : null;

  /// Writes what the option changed on the copy into the picked letters.
  /// Returns true when something was written.
  bool sync() {
    final now = _Look.of(proxy);
    final b = _base;
    final patch = TextRunStyle(
      range.start,
      range.end,
      font: now.font != b.font ? now.font : null,
      bold: now.bold != b.bold ? now.bold : null,
      italic: now.italic != b.italic ? now.italic : null,
      underline: now.underline != b.underline ? now.underline : null,
      size: now.size != b.size ? now.size : null,
      spacing: now.spacing != b.spacing ? now.spacing : null,
      alpha: now.alpha != b.alpha ? now.alpha : null,
      tex: now.tex != b.tex ? (now.texMap ?? false) : null,
    );
    _base = now;
    if (patch.isEmpty) return false;
    TextRunStyles.apply(real, range.start, range.end, patch);
    return true;
  }

  /// [build] is the normal panel builder; it is given the copy and a host that
  /// carries its changes over to the picked letters.
  Widget panel(EditorHost host, Widget? Function(EditorHost host, EditorElement element) build, {String? toolId}) {
    final scoped = _RangeHost(host, this);
    final Widget? body = toolId == 'size' ? _sizeBody(scoped) : build(scoped, proxy);
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      mainAxisSize: MainAxisSize.min,
      children: [
        if (body != null) body,
        const _SelectionHint(),
      ],
    );
  }

  /// Size of the picked letters: only the Font Size (the layer's own size
  /// panel stays with the whole text).
  Widget _sizeBody(EditorHost scoped) => PropertySlider(
        host: scoped,
        label: 'Font Size',
        value: proxy.fontSize.clamp(1.0, 200.0).toDouble(),
        min: 1,
        max: 200,
        onSet: (v) => proxy.fontSize = v,
        fmt: (v) => v.round().toString(),
      );
}

/// The look of the letters that the letter options can change.
class _Look {
  const _Look(this.font, this.bold, this.italic, this.underline, this.size, this.spacing, this.alpha, this.tex);

  final String font;
  final bool bold, italic, underline;
  final double size, spacing, alpha;

  /// Texture as JSON text ('' = none), so two looks compare by value.
  final String tex;

  Map<String, dynamic>? get texMap {
    if (tex.isEmpty) return null;
    return Map<String, dynamic>.from(jsonDecode(tex) as Map);
  }

  static _Look of(EditorElement p) {
    final t = p.ext[TextureSpec.key];
    return _Look(p.font, p.bold, p.italic, p.underline, p.fontSize, p.letterSpacing, p.opacity,
        t is Map ? jsonEncode(t) : '');
  }
}

/// Host handed to an option that edits the copy: everything goes to the real
/// editor, and every `changed()` first carries the copy's changes over.
class _RangeHost implements EditorHost, ElementResolver {
  _RangeHost(this.inner, this.scope);

  final EditorHost inner;
  final TextRangeScope scope;

  @override
  Project get project => inner.project;

  @override
  String get assets => inner.assets;

  @override
  void checkpoint() => inner.checkpoint();

  @override
  void changed() {
    scope.sync();
    inner.changed();
  }

  @override
  void setCompare(bool v) => inner.setCompare(v);

  @override
  void add(EditorElement e) => inner.add(e);

  @override
  void closePanel() => inner.closePanel();

  @override
  void showGuides(SnapGuides g) => inner.showGuides(g);

  @override
  EditorElement? resolveElement(String id) => id == scope.proxy.id ? scope.proxy : null;
}

/// Host of an option that edits the whole layer (see [TextRangeScope.wholeHost]).
class _WholeHost implements EditorHost {
  _WholeHost(this.inner, this.layer) : _base = _Look.of(layer);

  final EditorHost inner;
  final EditorElement layer;
  _Look _base;

  @override
  Project get project => inner.project;

  @override
  String get assets => inner.assets;

  @override
  void checkpoint() => inner.checkpoint();

  @override
  void changed() {
    final now = _Look.of(layer);
    final b = _base;
    final f = <String>{
      if (now.font != b.font) 'font',
      if (now.bold != b.bold) 'bold',
      if (now.italic != b.italic) 'italic',
      if (now.underline != b.underline) 'underline',
      if (now.size != b.size) 'size',
      if (now.spacing != b.spacing) 'spacing',
      if (now.tex != b.tex) 'tex',
    };
    _base = now;
    TextRunStyles.unset(layer, f);
    inner.changed();
  }

  @override
  void setCompare(bool v) => inner.setCompare(v);

  @override
  void add(EditorElement e) => inner.add(e);

  @override
  void closePanel() => inner.closePanel();

  @override
  void showGuides(SnapGuides g) => inner.showGuides(g);
}

class _SelectionHint extends StatelessWidget {
  const _SelectionHint();

  @override
  Widget build(BuildContext context) => const SizedBox.shrink();
}
