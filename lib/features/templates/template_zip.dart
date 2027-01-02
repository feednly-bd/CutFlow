import 'dart:io';
import 'dart:typed_data';
import 'package:archive/archive.dart';
import 'package:flutter/foundation.dart' show compute;

/// Template ZIP format.
///
/// ```
/// pixelor_template.json   marker + template name
/// project.json           the complete project (canvas, background, every layer)
/// assets/...             every picture the project uses
/// fonts/...              every custom font the text layers use
/// ```
const String kTemplateMarkerFile = 'pixelor_template.json';
const String kTemplateMetaFile = 'template.json';

/// Biggest ZIP accepted when a template is uploaded.
const int kMaxTemplateZipBytes = 400 * 1024 * 1024;

/// Biggest total size of everything inside an uploaded ZIP once unpacked.
const int kMaxTemplateUnpackedBytes = 900 * 1024 * 1024;

/// Result of [unzipTemplate].
class UnzipResult {
  const UnzipResult.ok() : error = null;
  const UnzipResult.fail(this.error);
  final String? error;
  bool get ok => error == null;
}

/// true when [rel] (a path inside the ZIP, already without any wrapper folder)
/// is a file a template may contain.
bool isAllowedTemplatePath(String rel) {
  if (rel == 'project.json' || rel == kTemplateMarkerFile) return true;
  return rel.startsWith('assets/') || rel.startsWith('fonts/');
}

/// Cleans a ZIP entry name: forward slashes only, no empty / `.` / `..` parts.
/// Returns null for anything unsafe (absolute path, drive letter, `..`).
String? safeEntryName(String raw) {
  final n = raw.replaceAll('\\', '/');
  if (n.startsWith('/') || n.contains(':')) return null;
  final parts = n.split('/');
  final out = <String>[];
  for (final p in parts) {
    if (p.isEmpty || p == '.') continue;
    if (p == '..') return null;
    out.add(p);
  }
  return out.isEmpty ? null : out.join('/');
}

// ---------------------------------------------------------------- pack

/// Packs files into a ZIP (in a background isolate).
///
/// [files]  = name inside the ZIP -> path of a file on disk (missing files are skipped).
/// [inline] = name inside the ZIP -> bytes held in memory.
Future<Uint8List> zipFiles(Map<String, String> files, Map<String, Uint8List> inline) {
  return compute(_zipSync, <String, dynamic>{'files': files, 'inline': inline});
}

Uint8List _zipSync(Map<String, dynamic> a) {
  final files = Map<String, String>.from(a['files'] as Map);
  final inline = Map<String, dynamic>.from(a['inline'] as Map);
  final arc = Archive();
  inline.forEach((name, data) {
    final b = data as Uint8List;
    arc.addFile(ArchiveFile(name, b.length, b));
  });
  for (final e in files.entries) {
    final f = File(e.value);
    if (!f.existsSync()) continue;
    final b = f.readAsBytesSync();
    arc.addFile(ArchiveFile(e.key, b.length, b));
  }
  final List<int>? out = ZipEncoder().encode(arc);
  if (out == null) throw StateError('ZIP could not be created');
  return Uint8List.fromList(out);
}

// ---------------------------------------------------------------- unpack

/// Unpacks a template ZIP into [destDir] (in a background isolate).
Future<UnzipResult> unzipTemplate(Uint8List bytes, String destDir) async {
  final r = await compute(_unzipSync, <String, dynamic>{'bytes': bytes, 'dest': destDir});
  final err = r['error'] as String?;
  return err == null ? const UnzipResult.ok() : UnzipResult.fail(err);
}

/// Synchronous version of [unzipTemplate] (also used by the tests).
UnzipResult unzipTemplateSync(Uint8List bytes, String destDir) {
  final err = _unzipSync(<String, dynamic>{'bytes': bytes, 'dest': destDir})['error'] as String?;
  return err == null ? const UnzipResult.ok() : UnzipResult.fail(err);
}

Map<String, dynamic> _unzipSync(Map<String, dynamic> a) {
  final bytes = a['bytes'] as Uint8List;
  final dest = a['dest'] as String;
  Map<String, dynamic> fail(String m) => <String, dynamic>{'error': m};

  Archive arc;
  try {
    arc = ZipDecoder().decodeBytes(bytes);
  } catch (_) {
    return fail('This is not a valid ZIP file');
  }

  // Only real files; names cleaned.
  final entries = <String, ArchiveFile>{};
  for (final f in arc.files) {
    if (!f.isFile) continue;
    final n = safeEntryName(f.name);
    if (n == null) continue;
    entries[n] = f;
  }

  // project.json at the top, or inside ONE wrapper folder (a re-zipped folder).
  String prefix = '';
  if (!entries.containsKey('project.json')) {
    String? found;
    for (final n in entries.keys) {
      final parts = n.split('/');
      if (parts.length == 2 && parts[1] == 'project.json') {
        found = '${parts[0]}/';
        break;
      }
    }
    if (found == null) return fail('This ZIP is not a PixeLor template (project.json is missing)');
    prefix = found;
  }

  var total = 0;
  final dir = Directory(dest);
  try {
    dir.createSync(recursive: true);
    for (final e in entries.entries) {
      if (!e.key.startsWith(prefix)) continue;
      final rel = e.key.substring(prefix.length);
      if (!isAllowedTemplatePath(rel)) continue;
      final data = e.value.content as List<int>;
      total += data.length;
      if (total > kMaxTemplateUnpackedBytes) return fail('This template is too large');
      final out = File('$dest/$rel');
      out.parent.createSync(recursive: true);
      out.writeAsBytesSync(data, flush: false);
    }
  } catch (_) {
    return fail('The template could not be unpacked');
  }
  if (!File('$dest/project.json').existsSync()) {
    return fail('This ZIP is not a PixeLor template (project.json is missing)');
  }
  return <String, dynamic>{'error': null};
}
