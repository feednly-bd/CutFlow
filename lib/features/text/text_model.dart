/// A selectable font: label shown in the UI and the font-family stored on
/// the element (`'default'` = app default font).
class TextFontChoice {
  const TextFontChoice(this.label, this.family);
  final String label;
  final String family;
}

const List<TextFontChoice> kTextFonts = [
  TextFontChoice('Default', 'default'),
  TextFontChoice('Serif', 'serif'),
  TextFontChoice('Mono', 'monospace'),
  TextFontChoice('Cursive', 'cursive'),
];

/// `EditorElement.align` values (index into `TextAlign.values`).
const int kAlignLeft = 0;
const int kAlignRight = 1;
const int kAlignCenter = 2;
