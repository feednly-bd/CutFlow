import 'package:flutter/material.dart';
import '../../core/models/project_model.dart';
import '../../core/services/project_service.dart';
import '../../shared/icons/icons.dart';
import '../../shared/widgets/file_thumb.dart';
import '../../app/theme/colors.dart';
import '../templates/template_store.dart';
import 'home_design.dart';

/// An app feature the search can find and start.
class SearchFeature {
  const SearchFeature(this.title, this.subtitle, this.icon, this.run, {this.keywords = ''});
  final String title;
  final String subtitle;
  final AppIconData icon;
  final VoidCallback run;

  /// Extra words (English and Bangla) that also find it.
  final String keywords;
}

/// Home > Search: features, templates and projects. Picking a result closes the
/// page and hands back what to run, so Home stays in charge of navigation.
class HomeSearchPage extends StatefulWidget {
  const HomeSearchPage({
    super.key,
    required this.features,
    required this.onProject,
    required this.onTemplate,
  });

  final List<SearchFeature> features;
  final void Function(ProjectInfo) onProject;
  final void Function(TemplateInfo) onTemplate;

  @override
  State<HomeSearchPage> createState() => _HomeSearchPageState();
}

class _HomeSearchPageState extends State<HomeSearchPage> {
  final TextEditingController _text = TextEditingController();
  String _query = '';
  List<ProjectInfo> _projects = const [];
  List<TemplateInfo> _templates = const [];

  @override
  void initState() {
    super.initState();
    _load();
  }

  @override
  void dispose() {
    _text.dispose();
    super.dispose();
  }

  Future<void> _load() async {
    try {
      final projects = await ProjectService.history();
      if (mounted) setState(() => _projects = projects);
    } catch (_) {}
    try {
      final templates = [
        ...await TemplateStore.instance.list(),
        ...await TemplateStore.instance.defaults(),
      ];
      if (mounted) setState(() => _templates = templates);
      await TemplateStore.instance.prepareThumbs(templates);
      if (mounted) setState(() {});
    } catch (_) {}
  }

  /// Every typed word must appear somewhere in [text].
  bool _matches(String text) {
    final hay = text.toLowerCase();
    return _query.toLowerCase().split(' ').every((w) => w.isEmpty || hay.contains(w));
  }

  void _run(VoidCallback action) => Navigator.pop(context, action);

  Widget _section(HomePalette hc, String title) => Padding(
        padding: const EdgeInsets.fromLTRB(20, 18, 20, 6),
        child: Text(title,
            style: TextStyle(fontSize: 13, fontWeight: FontWeight.w700, color: hc.emptyText)),
      );

  Widget _preview(HomePalette hc, String path, Object version) => SizedBox(
        width: 48,
        height: 48,
        child: ClipRRect(
          borderRadius: BorderRadius.circular(8),
          child: ColoredBox(
            color: hc.searchFill,
            child: FileThumb(
              path: path,
              version: version,
              placeholder: const Center(child: AppIcon(AppIcons.image, size: 24)),
            ),
          ),
        ),
      );

  @override
  Widget build(BuildContext context) {
    final hc = HomePalette.of(context);
    final searching = _query.trim().isNotEmpty;
    final features = [
      for (final f in widget.features)
        if (_matches('${f.title} ${f.keywords}')) f
    ];
    // Before anything is typed: the features and the newest projects.
    final projects = [
      for (final p in _projects)
        if (_matches(p.name)) p
    ];
    final shownProjects = searching ? projects : projects.take(kHomeProjectCount).toList();
    final templates = searching
        ? [
            for (final t in _templates)
              if (_matches('${t.name} template')) t
          ]
        : const <TemplateInfo>[];
    final nothing = features.isEmpty && shownProjects.isEmpty && templates.isEmpty;
    return Scaffold(
      backgroundColor: hc.page,
      appBar: AppBar(
        backgroundColor: hc.page,
        surfaceTintColor: Colors.transparent,
        scrolledUnderElevation: 0,
        leading: const AppBackButton(),
        titleSpacing: 0,
        title: Padding(
          padding: const EdgeInsets.only(right: 16),
          child: TextField(
            controller: _text,
            autofocus: true,
            textInputAction: TextInputAction.search,
            onChanged: (v) => setState(() => _query = v),
            style: TextStyle(fontSize: 16, color: hc.ink),
            decoration: InputDecoration(
              hintText: 'Search templates, projects, features...',
              hintStyle: TextStyle(fontSize: 15, color: hc.searchText),
              filled: true,
              fillColor: hc.searchFill,
              isDense: true,
              contentPadding: const EdgeInsets.symmetric(horizontal: 18, vertical: 12),
              border: OutlineInputBorder(
                  borderRadius: BorderRadius.circular(30), borderSide: BorderSide.none),
              enabledBorder: OutlineInputBorder(
                  borderRadius: BorderRadius.circular(30), borderSide: BorderSide.none),
              focusedBorder: OutlineInputBorder(
                  borderRadius: BorderRadius.circular(30), borderSide: BorderSide.none),
            ),
          ),
        ),
      ),
      body: nothing
          ? Center(child: Text('Nothing found', style: TextStyle(color: hc.emptyText)))
          : ListView(
              keyboardDismissBehavior: ScrollViewKeyboardDismissBehavior.onDrag,
              padding: const EdgeInsets.only(bottom: 24),
              children: [
                if (shownProjects.isNotEmpty) _section(hc, 'PROJECTS'),
                for (final p in shownProjects)
                  ListTile(
                    leading: _preview(
                        hc, p.thumb, '${p.updated.millisecondsSinceEpoch}_${p.thumbStamp}'),
                    title: Text(p.name, maxLines: 1, overflow: TextOverflow.ellipsis),
                    subtitle: Text(projectCardDate(p.updated)),
                    onTap: () => _run(() => widget.onProject(p)),
                  ),
                if (templates.isNotEmpty) _section(hc, 'TEMPLATES'),
                for (final t in templates)
                  ListTile(
                    leading: _preview(hc, t.thumb, t.created),
                    title: Text(t.name, maxLines: 1, overflow: TextOverflow.ellipsis),
                    onTap: () => _run(() => widget.onTemplate(t)),
                  ),
                if (features.isNotEmpty) _section(hc, 'FEATURES'),
                for (final f in features)
                  ListTile(
                    leading: SizedBox(
                      width: 48,
                      height: 48,
                      child: Center(child: AppIcon(f.icon, size: 28, color: hc.accent)),
                    ),
                    title: Text(f.title),
                    subtitle: Text(f.subtitle),
                    onTap: () => _run(f.run),
                  ),
              ],
            ),
    );
  }
}
