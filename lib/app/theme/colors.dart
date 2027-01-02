import 'package:flutter/material.dart';

/// THE one colour file of the app. Every UI colour (brand, panels, canvas helpers,
/// selection, checkerboards, overlays) is defined here - change a value in this file and
/// it changes everywhere it is used. Other files must not define colours of their own.
class AppColors {
  AppColors._();

  // ---- Brand -------------------------------------------------------------
  /// Seed colour for the Material 3 colour scheme.
  static const Color seed = Color(0xFF2563EB);

  /// Colour of every icon AND every icon name (label) in the app, light mode.
  static const Color iconLight = Color(0xFF71717A);

  /// Colour of every icon AND every icon name (label) in the app, dark mode.
  static const Color iconDark = Color(0xFFA1A1AA);

  /// The icon / icon-name colour for a theme [brightness].
  static Color iconFor(Brightness brightness) =>
      brightness == Brightness.dark ? iconDark : iconLight;

  // ---- Editor bottom bars --------------------------------------------------
  /// Floating toolbar card: a soft cool tint (not pure white, so it reads as its own surface
  /// above the white navigation bar).
  static const Color toolbarLight = Color(0xFFFFFFFF);
  static const Color toolbarDark = Color(0xFF141416);
  static const Color toolbarBorderLight = Color(0xFFE5E7EB);
  static const Color toolbarBorderDark = Color(0xFF2A2A30);

  /// The toolbar card colour / border for a theme [brightness].
  static Color toolbarFor(Brightness b) =>
      b == Brightness.dark ? toolbarDark : toolbarLight;
  static Color toolbarBorderFor(Brightness b) =>
      b == Brightness.dark ? toolbarBorderDark : toolbarBorderLight;

  /// Link / accent blue used for "See All".
  static const Color link = Color(0xFF3B82F6);

  // ---- Screenshot design (home / sheets / dialogs) -------------------------
  /// Bright blue of the home quick-action icons and the "+ project new" button.
  static const Color homeBlue = Color(0xFF2E9BFF);
  static const Color homeBlueDeep = Color(0xFF1E88E5);

  /// Teal of "Start from a Photo", "Save to gallery" and "Share".
  static const Color teal = Color(0xFF12B5A5);
  static const Color tealDeep = Color(0xFF0EA596);

  /// Indigo of the `color | Gradient` switch and the Done button.
  static const Color panelIndigo = Color(0xFF2563EB);

  /// Light grey page / field fills of the reference design.
  static const Color pageGrey = Color(0xFFF8F9FC);
  static const Color fieldGrey = Color(0xFFF1F3F7);
  static const Color labelGrey = Color(0xFF71717A);
  static const Color inkGrey = Color(0xFF18181B);

  /// Pink-red "Cancel" and teal "Ok" of the colour dialog.
  static const Color cancelPink = Color(0xFFE91E4D);

  /// Rainbow ring of the colour panel's Edit button.
  static const List<Color> rainbowRing = [
    Color(0xFFFF3B30),
    Color(0xFFFF9500),
    Color(0xFFFFCC00),
    Color(0xFF34C759),
    Color(0xFF00C7BE),
    Color(0xFF007AFF),
    Color(0xFFAF52DE),
    Color(0xFFFF2D55),
    Color(0xFFFF3B30),
  ];

  /// Realistic sky of the home hero (top -> horizon) and its cloud shading.
  static const Color skyTop = Color(0xFF7EC3EE);
  static const Color skyMid = Color(0xFFBFE3F7);
  static const Color skyHorizon = Color(0xFFEAF5FC);
  static const Color cloudShadow = Color(0xFFB9CFE2);
  static const Color cloudShade = Color(0xFFD7E6F2);
  static const Color sunGlow = Color(0xFFFFF3C4);

  // ---- Basics and transparent overlays -----------------------------------
  static const Color black = Color(0xFF000000);
  static const Color white = Color(0xFFFFFFFF);
  static const Color scrim = Color(0x99000000);
  static const Color black40 = Color(0x66000000);
  static const Color black33 = Color(0x55000000);
  static const Color black27 = Color(0x44000000);
  static const Color black25 = Color(0x40000000);
  static const Color black20 = Color(0x33000000);
  static const Color white80 = Color(0xCCFFFFFF);
  static const Color white67 = Color(0xAAFFFFFF);
  static const Color white45 = Color(0x73FFFFFF);
  static const Color whiteClear = Color(0x00FFFFFF);
  static const Color placeholderTint = Color(0x33888888);

  // ---- Greys --------------------------------------------------------------
  static const Color inactiveGrey = Color(0xFF9E9E9E);
  static const Color grey888 = Color(0xFF888888);
  static const Color grey666 = Color(0xFF666666);
  static const Color grey6B = Color(0xFF6B6B6B);
  static const Color grey444 = Color(0xFF444444);
  static const Color fieldFill = Color(0xFFF1F3F7);
  static const Color knobFill = Color(0xFFEDE7EE);
  static const Color blueGrey = Color(0xFF607D8B);

  // ---- Transparency checkerboards ----------------------------------------
  static const Color checkerLight = Color(0xFFEDEDED);
  static const Color checkerDark = Color(0xFFC8C8C8);
  static const Color checkerGrey = Color(0xFFD0D0D0);
  static const Color checkerCropDark = Color(0xFFCFCFCF);

  // ---- Selection, guides and handles -------------------------------------
  static const Color selectionBlue = Color(0xFF4F8CFF);
  static const Color selectionFill = Color(0x554F8CFF);
  static const Color selectionLocked = Color(0xFF8A94A6);
  static const Color snapGuide = Color(0xFFFF2D87);
  static const Color bezierBlue = Color(0xFF2F80ED);
  static const Color bezierHandleGrey = Color(0xFF8C8C8C);

  // ---- Panels, dialogs and pages -----------------------------------------
  static const Color blue = Color(0xFF2196F3);
  static const Color action = Color(0xFF009688);
  static const Color ratioPink = Color(0xFFE91E63);
  static const Color confirmRail = Color(0xFF8FAFAD);
  static const Color cropBackdrop = Color(0xFF101114);
  static const Color cropRatioBar = Color(
    0xFF2B2B2B,
  ); // dark strip with the aspect ratios
  static const Color cropToolBar = Color(
    0xFFFFFFFF,
  ); // white tool rows under it
  static const Color cropToolIcon = Color(0xFF1B1B1B);
  static const Color cropToolIconOff = Color(0x4D1B1B1B);
  static const Color eyedropperBar = Color(0xFF202020);
  static const Color eyedropperPanel = Color(0xFF263238);
  static const Color sliderFallback = Color(0xFF6750A4);
  static const Color hexAccent = Color(0xFFAB47BC);
  static const Color channelRed = Color(0xFFD32F2F);
  static const Color channelGreen = Color(0xFF689F38);
  static const Color channelBlue = Color(0xFF3949AB);

  // ---- Text input dialog (Add / Edit Text) ---------------------------------
  static const Color textEditPage = Color(0xFFF6F6F6);
  static const Color textEditButton = Color(0xFF528BFF);
  static const Color textEditField = Color(0xFFFAFAFA);
  static const Color textEditBorder = Color(0xFFEBEBEB);

  // ---- Shapes -------------------------------------------------------------
  /// Shape outlines in the shape gallery / type chooser.
  static const Color shapeGallery = Color(0xFF14B8A6);
  /// Fill of a newly added shape.
  static const int newShapeFill = 0xFFFFFFFF;
}

/// Colours of the home page (soft purple / white design in Light mode, deep violet in Dark
/// mode). Use `final hc = HomeColors.of(context);` and read `hc.ink`, `hc.page`, ... so the page
/// follows the app theme. Both palettes live here, the app's one colour file.
class HomeColors {
  const HomeColors._({
    required this.ink,
    required this.muted,
    required this.tagline,
    required this.purple,
    required this.purpleDeep,
    required this.purpleSoft,
    required this.lavender,
    required this.card,
    required this.cardBorder,
    required this.slot,
    required this.slotBorder,
    required this.shadow,
    required this.page,
    required this.badge,
    required this.pageTop,
    required this.blob,
    required this.waveViolet,
    required this.waveLilac,
    required this.waveViolet2,
    required this.waveLilac2,
    required this.buttonStart,
    required this.chip,
    required this.surface,
  });

  /// Yellow accent of the home headline ("Editor"), drawn over the hero photo in both themes.
  static const Color heroAccent = Color(0xFFFFD400);

  /// The palette for the current theme.
  static HomeColors of(BuildContext context) =>
      Theme.of(context).brightness == Brightness.dark ? dark : light;

  final Color ink;
  final Color muted;
  final Color tagline;
  final Color purple;
  final Color purpleDeep;
  final Color purpleSoft;
  final Color lavender;
  final Color card;
  final Color cardBorder;
  final Color slot;
  final Color slotBorder;
  final Color shadow;
  final Color page;
  final Color badge;
  final Color pageTop;
  final Color blob;
  final Color waveViolet;
  final Color waveLilac;
  final Color waveViolet2;
  final Color waveLilac2;
  final Color buttonStart;
  final Color chip;

  /// White cards (Project History, menu tiles) / their dark counterpart.
  final Color surface;

  static const HomeColors light = HomeColors._(
    ink: Color(0xFF18181B),
    muted: Color(0xFF71717A),
    tagline: Color(0xFF71717A),
    purple: Color(0xFF2E9BFF),
    purpleDeep: Color(0xFF1E88E5),
    purpleSoft: Color(0xFFBFE0FF),
    lavender: Color(0xFF7EC3EE),
    card: Color(0xFFFFFFFF),
    cardBorder: Color(0xFFE5E7EB),
    slot: Color(0xFFF1F3F7),
    slotBorder: Color(0xFFE5E7EB),
    shadow: Color(0xFF8FA3B8),
    page: Color(0xFFF8F9FC),
    badge: Color(0xFFEAF1FF),
    pageTop: Color(0xFFBFE3F7),
    blob: Color(0xFFBFE3F7),
    waveViolet: Color(0xFF7EC3EE),
    waveLilac: Color(0xFFD7E6F2),
    waveViolet2: Color(0xFF9FD0F2),
    waveLilac2: Color(0xFFEAF5FC),
    buttonStart: Color(0xFF2E9BFF),
    chip: Color(0xFFFFFFFF),
    surface: Color(0xFFFFFFFF),
  );

  static const HomeColors dark = HomeColors._(
    ink: Color(0xFFFFFFFF),
    muted: Color(0xFFA1A1AA),
    tagline: Color(0xFFA1A1AA),
    purple: Color(0xFF3B82F6),
    purpleDeep: Color(0xFF3B82F6),
    purpleSoft: Color(0xFF252B38),
    lavender: Color(0xFF3B82F6),
    card: Color(0xFF1E1E22),
    cardBorder: Color(0xFF2A2A30),
    slot: Color(0xFF19191D),
    slotBorder: Color(0xFF2A2A30),
    shadow: Color(0xFF000000),
    page: Color(0xFF0B0B0D),
    badge: Color(0xFF252B38),
    pageTop: Color(0xFF141416),
    blob: Color(0xFF141416),
    waveViolet: Color(0xFF141416),
    waveLilac: Color(0xFF1E1E22),
    waveViolet2: Color(0xFF141416),
    waveLilac2: Color(0xFF1E1E22),
    buttonStart: Color(0xFF3B82F6),
    chip: Color(0xFF1E1E22),
    surface: Color(0xFF1E1E22),
  );
}

/// Colours of the Home page layout (reference screenshot; Dark mode uses the
/// same layout on a near-black page).
class HomePalette {
  const HomePalette._({
    required this.page,
    required this.ink,
    required this.heading,
    required this.label,
    required this.circle,
    required this.ring,
    required this.accent,
    required this.searchFill,
    required this.searchText,
    required this.searchIcon,
    required this.emptyCircle,
    required this.emptyText,
    required this.button,
    required this.buttonText,
  });

  final Color page, ink, heading, label, circle, ring, accent;
  final Color searchFill, searchText, searchIcon, emptyCircle, emptyText;
  final Color button, buttonText;

  static HomePalette of(BuildContext context) =>
      Theme.of(context).brightness == Brightness.dark ? dark : light;

  static const HomePalette light = HomePalette._(
    page: Color(0xFFFFFFFF),
    ink: Color(0xFF111111),
    heading: Color(0xFF111827),
    label: Color(0xFF3A3B45),
    circle: Color(0xFFFFFFFF),
    ring: Color(0xFFE2E8F0),
    accent: Color(0xFF2189FF),
    searchFill: Color(0xFFF1F5FF),
    searchText: Color(0xFF6B7280),
    searchIcon: Color(0xFF55607A),
    emptyCircle: Color(0xFFE3EEFF),
    emptyText: Color(0xFF77787F),
    button: Color(0xFF111111),
    buttonText: Color(0xFFFFFFFF),
  );

  static const HomePalette dark = HomePalette._(
    page: Color(0xFF0B0B0D),
    ink: Color(0xFFFFFFFF),
    heading: Color(0xFFF4F4F5),
    label: Color(0xFFD4D4D8),
    circle: Color(0xFF141417),
    ring: Color(0xFF2A2E38),
    accent: Color(0xFF3B93FF),
    searchFill: Color(0xFF191D27),
    searchText: Color(0xFF9CA3AF),
    searchIcon: Color(0xFF9CA3AF),
    emptyCircle: Color(0xFF16233A),
    emptyText: Color(0xFFA1A1AA),
    button: Color(0xFFFFFFFF),
    buttonText: Color(0xFF111111),
  );
}

/// THE central colour tokens of the app (Dark / Light palettes). Every UI
/// element reads its colour from here through the theme; no screen defines
/// its own UI colours.
class AppPalette extends ThemeExtension<AppPalette> {
  const AppPalette({
    required this.mainBackground,
    required this.secondaryBackground,
    required this.cardBackground,
    required this.toolbarBackground,
    required this.popupBackground,
    required this.inputBackground,
    required this.border,
    required this.primaryText,
    required this.secondaryText,
    required this.disabledText,
    required this.primaryButton,
    required this.buttonText,
    required this.activeIcon,
    required this.inactiveIcon,
    required this.selectedBackground,
  });

  final Color mainBackground, secondaryBackground, cardBackground;
  final Color toolbarBackground, popupBackground, inputBackground;
  final Color border, primaryText, secondaryText, disabledText;
  final Color primaryButton, buttonText, activeIcon, inactiveIcon;
  final Color selectedBackground;

  static const AppPalette dark = AppPalette(
    mainBackground: Color(0xFF0B0B0D),
    secondaryBackground: Color(0xFF141416),
    cardBackground: Color(0xFF1E1E22),
    toolbarBackground: Color(0xFF141416),
    popupBackground: Color(0xFF1E1E22),
    inputBackground: Color(0xFF19191D),
    border: Color(0xFF2A2A30),
    primaryText: Color(0xFFFFFFFF),
    secondaryText: Color(0xFFA1A1AA),
    disabledText: Color(0xFF62626B),
    primaryButton: Color(0xFF3B82F6),
    buttonText: Color(0xFFFFFFFF),
    activeIcon: Color(0xFF3B82F6),
    inactiveIcon: Color(0xFFA1A1AA),
    selectedBackground: Color(0xFF252B38),
  );

  static const AppPalette light = AppPalette(
    mainBackground: Color(0xFFF8F9FC),
    secondaryBackground: Color(0xFFFFFFFF),
    cardBackground: Color(0xFFFFFFFF),
    toolbarBackground: Color(0xFFFFFFFF),
    popupBackground: Color(0xFFFFFFFF),
    inputBackground: Color(0xFFF1F3F7),
    border: Color(0xFFE5E7EB),
    primaryText: Color(0xFF18181B),
    secondaryText: Color(0xFF71717A),
    disabledText: Color(0xFFA1A1AA),
    primaryButton: Color(0xFF2563EB),
    buttonText: Color(0xFFFFFFFF),
    activeIcon: Color(0xFF2563EB),
    inactiveIcon: Color(0xFF71717A),
    selectedBackground: Color(0xFFEAF1FF),
  );

  static AppPalette of(BuildContext context) =>
      Theme.of(context).extension<AppPalette>() ??
      (Theme.of(context).brightness == Brightness.dark ? dark : light);

  @override
  AppPalette copyWith({
    Color? mainBackground,
    Color? secondaryBackground,
    Color? cardBackground,
    Color? toolbarBackground,
    Color? popupBackground,
    Color? inputBackground,
    Color? border,
    Color? primaryText,
    Color? secondaryText,
    Color? disabledText,
    Color? primaryButton,
    Color? buttonText,
    Color? activeIcon,
    Color? inactiveIcon,
    Color? selectedBackground,
  }) => AppPalette(
    mainBackground: mainBackground ?? this.mainBackground,
    secondaryBackground: secondaryBackground ?? this.secondaryBackground,
    cardBackground: cardBackground ?? this.cardBackground,
    toolbarBackground: toolbarBackground ?? this.toolbarBackground,
    popupBackground: popupBackground ?? this.popupBackground,
    inputBackground: inputBackground ?? this.inputBackground,
    border: border ?? this.border,
    primaryText: primaryText ?? this.primaryText,
    secondaryText: secondaryText ?? this.secondaryText,
    disabledText: disabledText ?? this.disabledText,
    primaryButton: primaryButton ?? this.primaryButton,
    buttonText: buttonText ?? this.buttonText,
    activeIcon: activeIcon ?? this.activeIcon,
    inactiveIcon: inactiveIcon ?? this.inactiveIcon,
    selectedBackground: selectedBackground ?? this.selectedBackground,
  );

  @override
  AppPalette lerp(ThemeExtension<AppPalette>? other, double t) {
    if (other is! AppPalette) return this;
    Color c(Color a, Color b) => Color.lerp(a, b, t)!;
    return AppPalette(
      mainBackground: c(mainBackground, other.mainBackground),
      secondaryBackground: c(secondaryBackground, other.secondaryBackground),
      cardBackground: c(cardBackground, other.cardBackground),
      toolbarBackground: c(toolbarBackground, other.toolbarBackground),
      popupBackground: c(popupBackground, other.popupBackground),
      inputBackground: c(inputBackground, other.inputBackground),
      border: c(border, other.border),
      primaryText: c(primaryText, other.primaryText),
      secondaryText: c(secondaryText, other.secondaryText),
      disabledText: c(disabledText, other.disabledText),
      primaryButton: c(primaryButton, other.primaryButton),
      buttonText: c(buttonText, other.buttonText),
      activeIcon: c(activeIcon, other.activeIcon),
      inactiveIcon: c(inactiveIcon, other.inactiveIcon),
      selectedBackground: c(selectedBackground, other.selectedBackground),
    );
  }
}
