import 'dart:math' as math;
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import '../../core/models/project_model.dart';
import '../../shared/icons/icons.dart';
import '../../shared/widgets/file_thumb.dart';
import '../../app/theme/colors.dart';

/// Most projects shown on Home; the rest live in Project History.
const int kHomeProjectCount = 7;

/// Lines under the greeting. A different one is shown every time.
const List<String> kHomeQuotes = [
  "Let's create something awesome today",
  'Every great design starts with one idea',
  'Your imagination is the only limit',
  'Small details make big designs',
  'Make something you are proud of',
  'Colors speak louder than words',
  'Create first, perfect later',
  'A blank canvas is full of chances',
  'Turn your moments into art',
  'Good design tells a story',
  'Try something new today',
  'Your next masterpiece is one tap away',
];

/// A random quote that is not [previous].
String nextHomeQuote([String? previous]) {
  final choices = [for (final q in kHomeQuotes) if (q != previous) q];
  return choices[math.Random().nextInt(choices.length)];
}

/// The PixeLor logo mark (assets/branding/pixelor_logo.png).
class PixelorLogo extends StatelessWidget {
  const PixelorLogo({super.key, this.size = 36});
  final double size;

  @override
  Widget build(BuildContext context) => Image.asset(
        'assets/branding/pixelor_logo.png',
        width: size,
        height: size,
        fit: BoxFit.contain,
        filterQuality: FilterQuality.high,
      );
}

/// Round outlined menu button at the top right of Home.
class HomeMenuButtonFace extends StatelessWidget {
  const HomeMenuButtonFace({super.key, this.s = 1});
  final double s;

  @override
  Widget build(BuildContext context) {
    final hc = HomePalette.of(context);
    return Container(
      width: 43 * s,
      height: 43 * s,
      decoration: BoxDecoration(
        color: hc.circle,
        shape: BoxShape.circle,
        border: Border.all(color: hc.ring, width: 1.4),
      ),
      child: Center(child: AppIcon(AppIcons.menu, size: 24 * s, color: hc.ink)),
    );
  }
}

/// The search pill; tapping it opens the search page.
class HomeSearchBar extends StatelessWidget {
  const HomeSearchBar({super.key, required this.onTap, this.s = 1});
  final VoidCallback onTap;
  final double s;

  @override
  Widget build(BuildContext context) {
    final hc = HomePalette.of(context);
    return Semantics(
      button: true,
      label: 'Search',
      child: Material(
        color: hc.searchFill,
        shape: const StadiumBorder(),
        clipBehavior: Clip.antiAlias,
        child: InkWell(
          onTap: onTap,
          child: SizedBox(
            height: 46 * s,
            child: Row(
              children: [
                SizedBox(width: 23 * s),
                Icon(Icons.search_rounded, size: 24 * s, color: hc.searchIcon),
                SizedBox(width: 11 * s),
                Expanded(
                  child: Text(
                    'Search templates, projects, features...',
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: TextStyle(fontSize: 15.5 * s, color: hc.searchText),
                  ),
                ),
                SizedBox(width: 12 * s),
              ],
            ),
          ),
        ),
      ),
    );
  }
}

/// The four quick actions of the home design.
enum HomeQuickKind { filter, template, removeBg, collage }

/// Outlined circle with a blue glyph, label under it (Filter / Template /
/// Remove BG / Collage).
class HomeQuickAction extends StatelessWidget {
  const HomeQuickAction({
    super.key,
    required this.kind,
    required this.label,
    required this.onTap,
    this.s = 1,
  });

  final HomeQuickKind kind;
  final String label;
  final VoidCallback onTap;
  final double s;

  @override
  Widget build(BuildContext context) {
    final hc = HomePalette.of(context);
    return Semantics(
      button: true,
      label: label,
      child: InkWell(
        onTap: onTap,
        borderRadius: BorderRadius.circular(32 * s),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            Container(
              width: 64 * s,
              height: 64 * s,
              decoration: BoxDecoration(
                color: hc.circle,
                shape: BoxShape.circle,
                border: Border.all(color: hc.ring, width: 1.4),
              ),
              child: Center(
                child: CustomPaint(
                  size: Size(36 * s, 36 * s),
                  painter: _QuickGlyphPainter(kind, hc.accent),
                ),
              ),
            ),
            SizedBox(height: 11 * s),
            Text(
              label,
              maxLines: 1,
              style: TextStyle(
                fontSize: 16 * s,
                fontWeight: FontWeight.w700,
                color: hc.label,
              ),
            ),
          ],
        ),
      ),
    );
  }
}

/// Blue line glyphs drawn exactly like the reference icons.
class _QuickGlyphPainter extends CustomPainter {
  _QuickGlyphPainter(this.kind, this.color);
  final HomeQuickKind kind;
  final Color color;

  @override
  void paint(Canvas canvas, Size size) {
    final w = size.width, h = size.height;
    final stroke = Paint()
      ..color = color
      ..style = PaintingStyle.stroke
      ..strokeWidth = w * 0.085
      ..strokeCap = StrokeCap.round
      ..strokeJoin = StrokeJoin.round;
    switch (kind) {
      case HomeQuickKind.filter:
        // Flower: six rings that meet in the middle.
        final c = Offset(w / 2, h / 2);
        for (var i = 0; i < 6; i++) {
          final a = i * math.pi / 3 - math.pi / 2;
          final p = c + Offset(math.cos(a), math.sin(a)) * w * 0.24;
          canvas.drawCircle(p, w * 0.22, stroke);
        }
      case HomeQuickKind.template:
        // Wide bar on top, two squares under it.
        void box(double x, double y, double bw, double bh) => canvas.drawRRect(
              RRect.fromRectAndRadius(
                  Rect.fromLTWH(x, y, bw, bh), Radius.circular(w * 0.09)),
              stroke,
            );
        box(w * 0.14, h * 0.14, w * 0.72, h * 0.26);
        box(w * 0.14, h * 0.54, w * 0.32, h * 0.32);
        box(w * 0.54, h * 0.54, w * 0.32, h * 0.32);
      case HomeQuickKind.removeBg:
        // Person inside a dashed rounded square.
        final r = Rect.fromLTWH(w * 0.10, h * 0.10, w * 0.80, h * 0.80);
        final path = Path()
          ..addRRect(RRect.fromRectAndRadius(r, Radius.circular(w * 0.16)));
        for (final m in path.computeMetrics()) {
          var d = 0.0;
          while (d < m.length) {
            canvas.drawPath(m.extractPath(d, math.min(d + w * 0.14, m.length)), stroke);
            d += w * 0.24;
          }
        }
        canvas.drawCircle(Offset(w / 2, h * 0.40), w * 0.13, Paint()..color = color);
        final shoulders = Path()
          ..moveTo(w * 0.28, h * 0.80)
          ..quadraticBezierTo(w / 2, h * 0.52, w * 0.72, h * 0.80);
        canvas.drawPath(shoulders, stroke);
      case HomeQuickKind.collage:
        // Two tall blocks and two small blocks.
        void box(double x, double y, double bw, double bh) => canvas.drawRRect(
              RRect.fromRectAndRadius(
                  Rect.fromLTWH(x, y, bw, bh), Radius.circular(w * 0.09)),
              stroke,
            );
        box(w * 0.12, h * 0.12, w * 0.30, h * 0.52);
        box(w * 0.12, h * 0.74, w * 0.30, h * 0.14);
        box(w * 0.58, h * 0.12, w * 0.30, h * 0.30);
        box(w * 0.58, h * 0.52, w * 0.30, h * 0.36);
    }
  }

  @override
  bool shouldRepaint(covariant _QuickGlyphPainter old) =>
      old.kind != kind || old.color != color;
}

/// "No projects yet": shown under My Project before the first project.
class HomeEmptyProjects extends StatelessWidget {
  const HomeEmptyProjects({super.key, required this.onTap, this.s = 1});
  final VoidCallback onTap;
  final double s;

  @override
  Widget build(BuildContext context) {
    final hc = HomePalette.of(context);
    return Column(
      mainAxisSize: MainAxisSize.min,
      children: [
        Semantics(
          button: true,
          label: 'Create a project',
          child: GestureDetector(
            onTap: onTap,
            child: CustomPaint(
              size: Size(115 * s, 115 * s),
              painter: _EmptyArtPainter(hc.emptyCircle, hc.accent),
            ),
          ),
        ),
        SizedBox(height: 13 * s),
        Text(
          'No projects yet',
          style: TextStyle(fontSize: 25 * s, fontWeight: FontWeight.w800, color: hc.heading),
        ),
        SizedBox(height: 8 * s),
        FittedBox(
          fit: BoxFit.scaleDown,
          child: Text(
            'Your creations will appear here.\n'
            'Start your first project and bring your ideas to life.',
            textAlign: TextAlign.center,
            style: TextStyle(fontSize: 13.5 * s, height: 1.4, color: hc.emptyText),
          ),
        ),
      ],
    );
  }
}

/// Picture frame with a plus badge on a soft blue circle (drawn on a 337 grid,
/// the size of the reference artwork).
class _EmptyArtPainter extends CustomPainter {
  const _EmptyArtPainter(this.circle, this.accent);
  final Color circle;
  final Color accent;

  @override
  void paint(Canvas canvas, Size size) {
    canvas.scale(size.width / 337);
    const centre = Offset(168.5, 168.5);
    canvas.drawCircle(centre, 168.5, Paint()..color = circle);
    final line = Paint()
      ..color = accent
      ..style = PaintingStyle.stroke
      ..strokeWidth = 11
      ..strokeCap = StrokeCap.round
      ..strokeJoin = StrokeJoin.round;
    canvas.drawRRect(
      RRect.fromRectAndRadius(const Rect.fromLTRB(95, 99, 239, 232), const Radius.circular(22)),
      line,
    );
    final fill = Paint()..color = accent;
    canvas.drawPath(
      Path()
        ..moveTo(115, 199)
        ..lineTo(157, 147)
        ..lineTo(205, 199)
        ..close(),
      fill,
    );
    canvas.drawCircle(const Offset(190, 137), 13, fill);
    // the plus badge, with a gap cut around it
    const badge = Offset(222, 216);
    canvas.drawCircle(badge, 55, Paint()..color = circle);
    canvas.drawCircle(badge, 46, fill);
    final plus = Paint()
      ..color = AppColors.white
      ..strokeWidth = 9
      ..strokeCap = StrokeCap.round;
    canvas.drawLine(badge + const Offset(-21, 0), badge + const Offset(21, 0), plus);
    canvas.drawLine(badge + const Offset(0, -21), badge + const Offset(0, 21), plus);
  }

  @override
  bool shouldRepaint(covariant _EmptyArtPainter old) =>
      old.circle != circle || old.accent != accent;
}

const _months = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];

/// "30 Dec 2026 8:30" - the date line on a project card.
String projectCardDate(DateTime t) =>
    '${t.day} ${_months[t.month - 1]} ${t.year} ${t.hour}:${t.minute.toString().padLeft(2, '0')}';

/// The sideways row of the newest projects. Scrolling to its end and pulling
/// further fills a ring; letting go then opens Project History.
class HomeProjectRow extends StatefulWidget {
  const HomeProjectRow({
    super.key,
    required this.items,
    required this.onOpen,
    required this.onHistory,
    this.s = 1,
  });

  final List<ProjectInfo> items;
  final void Function(ProjectInfo) onOpen;
  final VoidCallback onHistory;
  final double s;

  @override
  State<HomeProjectRow> createState() => _HomeProjectRowState();
}

class _HomeProjectRowState extends State<HomeProjectRow> {
  /// Overscroll (after the bounce resistance) that opens Project History.
  static const double _trigger = 56;

  final ValueNotifier<double> _pull = ValueNotifier<double>(0);
  bool _armed = false;

  @override
  void dispose() {
    _pull.dispose();
    super.dispose();
  }

  bool _onScroll(ScrollNotification n) {
    final m = n.metrics;
    final over = math.max(0.0, m.pixels - m.maxScrollExtent);
    _pull.value = over;
    final finger = n is ScrollUpdateNotification && n.dragDetails != null ||
        n is OverscrollNotification && n.dragDetails != null;
    if (finger) {
      final armed = over >= _trigger;
      if (armed && !_armed) HapticFeedback.mediumImpact();
      _armed = armed;
    } else if (_armed && (n is ScrollUpdateNotification || n is ScrollEndNotification)) {
      // the finger left the screen while the ring was full
      _armed = false;
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (mounted) widget.onHistory();
      });
    }
    return false;
  }

  @override
  Widget build(BuildContext context) {
    final s = widget.s;
    // Exactly three cards fill the row: side margins and gaps are all equal,
    // so the fourth card starts just past the screen edge.
    final edge = 20 * s;
    return LayoutBuilder(builder: (context, box) {
    final cardW = (box.maxWidth - 4 * edge) / 3;
    final cardH = cardW * 164 / 128;
    return SizedBox(
      height: cardH,
      child: Stack(
        children: [
          Positioned(
            right: 6 * s,
            top: 0,
            bottom: 0,
            child: Center(
              child: ValueListenableBuilder<double>(
                valueListenable: _pull,
                builder: (context, over, _) =>
                    _PullHint(progress: (over / _trigger).clamp(0.0, 1.0).toDouble(), s: s),
              ),
            ),
          ),
          Positioned.fill(
            child: NotificationListener<ScrollNotification>(
              onNotification: _onScroll,
              child: ListView.separated(
                scrollDirection: Axis.horizontal,
                physics: const BouncingScrollPhysics(parent: AlwaysScrollableScrollPhysics()),
                padding: EdgeInsets.symmetric(horizontal: edge),
                itemCount: widget.items.length,
                separatorBuilder: (_, __) => SizedBox(width: edge),
                itemBuilder: (context, i) => _ProjectCard(
                    p: widget.items[i], onOpen: widget.onOpen, s: s, width: cardW, height: cardH),
              ),
            ),
          ),
        ],
      ),
    );
    });
  }
}

/// Ring that fills while the row is pulled past its end.
class _PullHint extends StatelessWidget {
  const _PullHint({required this.progress, required this.s});
  final double progress;
  final double s;

  @override
  Widget build(BuildContext context) {
    if (progress <= 0) return const SizedBox.shrink();
    final hc = HomePalette.of(context);
    final full = progress >= 1;
    return Opacity(
      opacity: progress,
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: [
          AnimatedScale(
            scale: full ? 1.15 : 0.7 + 0.3 * progress,
            duration: const Duration(milliseconds: 160),
            curve: Curves.easeOutBack,
            child: SizedBox(
              width: 44 * s,
              height: 44 * s,
              child: Stack(
                fit: StackFit.expand,
                children: [
                  CircularProgressIndicator(
                    value: progress,
                    strokeWidth: 3,
                    color: hc.accent,
                    backgroundColor: hc.ring,
                  ),
                  Center(
                    child: Transform.rotate(
                      angle: math.pi * (1 - progress),
                      child: Icon(Icons.arrow_forward_rounded, size: 22 * s, color: hc.accent),
                    ),
                  ),
                ],
              ),
            ),
          ),
          SizedBox(height: 8 * s),
          Text(
            full ? 'Release' : 'History',
            style: TextStyle(fontSize: 11 * s, fontWeight: FontWeight.w700, color: hc.accent),
          ),
        ],
      ),
    );
  }
}

/// One project card: preview only (tap = open), name + date at the bottom.
/// Saving / duplicating / deleting live in Project History.
class _ProjectCard extends StatelessWidget {
  const _ProjectCard({
    required this.p,
    required this.onOpen,
    required this.s,
    required this.width,
    required this.height,
  });
  final ProjectInfo p;
  final void Function(ProjectInfo) onOpen;
  final double s;
  final double width;
  final double height;

  @override
  Widget build(BuildContext context) {
    return Tooltip(
      message: p.name,
      child: Material(
        color: HomeColors.of(context).slot,
        shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(14 * s)),
        clipBehavior: Clip.antiAlias,
        child: InkWell(
          onTap: () => onOpen(p),
          child: SizedBox(
            width: width,
            height: height,
            child: Stack(
              fit: StackFit.expand,
              children: [
                FileThumb(
                  path: p.thumb,
                  version: '${p.updated.millisecondsSinceEpoch}_${p.thumbStamp}',
                  placeholder: Center(child: AppIcon(AppIcons.image, size: 34 * s)),
                ),
                Positioned(
                  left: 0,
                  right: 0,
                  bottom: 0,
                  child: Container(
                    padding: EdgeInsets.fromLTRB(8 * s, 16 * s, 6 * s, 7 * s),
                    decoration: BoxDecoration(
                      gradient: LinearGradient(
                        begin: Alignment.topCenter,
                        end: Alignment.bottomCenter,
                        colors: [
                          AppColors.black.withValues(alpha: 0.0),
                          AppColors.black.withValues(alpha: 0.45),
                        ],
                      ),
                    ),
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      mainAxisSize: MainAxisSize.min,
                      children: [
                        Text(
                          p.name,
                          maxLines: 1,
                          overflow: TextOverflow.ellipsis,
                          style: TextStyle(
                            fontSize: 13.5 * s,
                            fontWeight: FontWeight.w600,
                            color: AppColors.white,
                          ),
                        ),
                        Text(
                          projectCardDate(p.updated),
                          maxLines: 1,
                          style: TextStyle(
                            fontSize: 9.5 * s,
                            color: AppColors.white.withValues(alpha: 0.9),
                          ),
                        ),
                      ],
                    ),
                  ),
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }
}
