import 'package:flutter/material.dart';
import 'package:url_launcher/url_launcher.dart';
import '../../app/theme/colors.dart';
import '../../core/services/app_settings.dart';
import '../../core/utils/app_info.dart';
import '../../shared/icons/icons.dart';
import 'home_design.dart';

/// Home > Menu: a modern bottom sheet (brand header, Settings, About).
Future<void> showHomeMenu(BuildContext context) {
  final host = context;
  return showModalBottomSheet<void>(
    context: context,
    isScrollControlled: true,
    useSafeArea: true,
    backgroundColor: Colors.transparent,
    builder: (ctx) => _MenuSheet(
      onAbout: () async {
        Navigator.pop(ctx);
        var ok = false;
        try {
          ok = await launchUrl(Uri.parse(AppInfo.privacyPolicy),
              mode: LaunchMode.externalApplication);
        } catch (_) {}
        if (!ok && host.mounted) {
          ScaffoldMessenger.of(host)
            ..hideCurrentSnackBar()
            ..showSnackBar(
                const SnackBar(content: Text('Could not open the link')));
        }
      },
    ),
  );
}

class _MenuSheet extends StatelessWidget {
  const _MenuSheet({required this.onAbout});
  final VoidCallback onAbout;

  @override
  Widget build(BuildContext context) {
    final hc = HomeColors.of(context);
    return Container(
      decoration: BoxDecoration(
        color: hc.page,
        borderRadius: const BorderRadius.vertical(top: Radius.circular(32)),
      ),
      child: SafeArea(
        top: false,
        child: SingleChildScrollView(
          padding: const EdgeInsets.fromLTRB(16, 10, 16, 18),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Center(
                child: Container(
                  width: 44,
                  height: 5,
                  decoration: BoxDecoration(
                    color: hc.purpleSoft,
                    borderRadius: BorderRadius.circular(3),
                  ),
                ),
              ),
              const SizedBox(height: 16),
              const _BrandHeader(),
              const _SectionLabel('SETTINGS'),
              const _ThemeTile(),
              const SizedBox(height: 12),
              const _ToolbarToggleTile(),
              const _SectionLabel('INFO'),
              _MenuTile(
                icon: AppIcons.info,
                title: 'About PixeLor',
                trailing: const AppIcon(AppIcons.chevronRight),
                onTap: onAbout,
              ),
              const SizedBox(height: 16),
              Center(
                child: Text(
                  AppInfo.name,
                  style: TextStyle(fontSize: 12.5, color: hc.tagline),
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

class _BrandHeader extends StatelessWidget {
  const _BrandHeader();

  @override
  Widget build(BuildContext context) {
    final hc = HomeColors.of(context);
    // The brand card keeps its blue gradient in both themes (white text on it).
    return Container(
      padding: const EdgeInsets.all(16),
      decoration: BoxDecoration(
        borderRadius: BorderRadius.circular(26),
        gradient: LinearGradient(
          begin: Alignment.topLeft,
          end: Alignment.bottomRight,
          colors: [AppColors.homeBlue, AppColors.homeBlueDeep],
        ),
        boxShadow: [
          BoxShadow(
            color: hc.shadow.withValues(alpha: 0.28),
            blurRadius: 20,
            offset: const Offset(0, 8),
          ),
        ],
      ),
      child: Row(
        children: [
          Container(
            padding: const EdgeInsets.all(8),
            decoration: BoxDecoration(
                color: Colors.white, borderRadius: BorderRadius.circular(18)),
            child: const PixelorLogo(size: 40),
          ),
          const SizedBox(width: 14),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                const Text(
                  AppInfo.name,
                  style: TextStyle(
                      fontSize: 24,
                      fontWeight: FontWeight.w800,
                      color: Colors.white),
                ),
              ],
            ),
          ),
        ],
      ),
    );
  }
}

class _SectionLabel extends StatelessWidget {
  const _SectionLabel(this.text);
  final String text;

  @override
  Widget build(BuildContext context) => Padding(
        padding: const EdgeInsets.fromLTRB(6, 18, 0, 8),
        child: Text(
          text,
          style: TextStyle(
            fontSize: 12,
            fontWeight: FontWeight.w800,
            letterSpacing: 1.2,
            color: HomeColors.of(context).tagline,
          ),
        ),
      );
}

class _MenuTile extends StatelessWidget {
  const _MenuTile({
    required this.icon,
    required this.title,
    this.subtitle = '',
    required this.trailing,
    this.onTap,
  });

  final AppIconData icon;
  final String title, subtitle;
  final Widget trailing;
  final VoidCallback? onTap;

  @override
  Widget build(BuildContext context) {
    final hc = HomeColors.of(context);
    const r = BorderRadius.all(Radius.circular(22));
    return Container(
      decoration: BoxDecoration(
        borderRadius: r,
        boxShadow: [
          BoxShadow(
            color: hc.shadow.withValues(alpha: 0.08),
            blurRadius: 16,
            offset: const Offset(0, 5),
          ),
        ],
      ),
      child: Material(
        color: hc.surface,
        borderRadius: r,
        clipBehavior: Clip.antiAlias,
        child: InkWell(
          onTap: onTap,
          child: Padding(
            padding: const EdgeInsets.fromLTRB(14, 12, 12, 12),
            child: Row(
              children: [
                Container(
                  width: 44,
                  height: 44,
                  decoration:
                      BoxDecoration(color: hc.badge, shape: BoxShape.circle),
                  child: Center(child: AppIcon(icon)),
                ),
                const SizedBox(width: 14),
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      Text(
                        title,
                        style: TextStyle(
                            fontSize: 16,
                            fontWeight: FontWeight.w700,
                            color: hc.ink),
                      ),
                      if (subtitle.isNotEmpty) Text(subtitle,
                          style: TextStyle(fontSize: 12.5, color: hc.muted)),
                    ],
                  ),
                ),
                trailing,
              ],
            ),
          ),
        ),
      ),
    );
  }
}

/// "Toolbar & Navigation Bar" switch. It flips while the sheet stays open.
class _ToolbarToggleTile extends StatefulWidget {
  const _ToolbarToggleTile();

  @override
  State<_ToolbarToggleTile> createState() => _ToolbarToggleTileState();
}

class _ToolbarToggleTileState extends State<_ToolbarToggleTile> {
  @override
  Widget build(BuildContext context) {
    final hc = HomeColors.of(context);
    final on = AppSettings.instance.toolbarToggle;
    void set(bool v) {
      AppSettings.instance.setToolbarToggle(v);
      setState(() {});
    }

    return _MenuTile(
      icon: AppIcons.sliders,
      title: 'Toolbar & Navigation Bar',
      onTap: () => set(!on),
      trailing: Switch(
        value: on,
        onChanged: set,
        activeTrackColor: hc.purple,
        thumbColor: const WidgetStatePropertyAll<Color>(Colors.white),
      ),
    );
  }
}

/// "Theme": System Default / Light / Dark. Applies at once and is kept
/// across restarts (AppSettings).
class _ThemeTile extends StatelessWidget {
  const _ThemeTile();

  @override
  Widget build(BuildContext context) {
    final hc = HomeColors.of(context);
    return ListenableBuilder(
      listenable: AppSettings.instance,
      builder: (context, _) {
        final cur = AppSettings.instance.themeMode;
        return Container(
          decoration: BoxDecoration(
            color: hc.surface,
            borderRadius: BorderRadius.circular(22),
            boxShadow: [
              BoxShadow(
                  color: hc.shadow.withValues(alpha: 0.08),
                  blurRadius: 16,
                  offset: const Offset(0, 5))
            ],
          ),
          padding: const EdgeInsets.fromLTRB(14, 12, 12, 12),
          child: Row(
            children: [
              Container(
                width: 44,
                height: 44,
                decoration:
                    BoxDecoration(color: hc.badge, shape: BoxShape.circle),
                child: const Center(child: AppIcon(AppIcons.eye)),
              ),
              const SizedBox(width: 14),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    Text('Theme',
                        style: TextStyle(
                            fontSize: 16,
                            fontWeight: FontWeight.w700,
                            color: hc.ink)),
                    const SizedBox(height: 2),
                    Text(
                      switch (cur) {
                        ThemeMode.dark => 'Dark Mode',
                        ThemeMode.light => 'Light Mode',
                        ThemeMode.system => 'System Default',
                      },
                      style: TextStyle(fontSize: 12.5, color: hc.muted),
                    ),
                  ],
                ),
              ),
              SegmentedButton<ThemeMode>(
                showSelectedIcon: false,
                segments: const [
                  ButtonSegment(value: ThemeMode.system, label: Text('System')),
                  ButtonSegment(value: ThemeMode.light, label: Text('Light')),
                  ButtonSegment(value: ThemeMode.dark, label: Text('Dark')),
                ],
                selected: {cur},
                onSelectionChanged: (v) =>
                    AppSettings.instance.setThemeMode(v.first),
              ),
            ],
          ),
        );
      },
    );
  }
}
