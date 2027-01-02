import 'dart:math' as math;
import 'dart:typed_data';
import 'package:flutter/foundation.dart' show compute;
import 'package:pointycastle/export.dart';

/// Secure template container (`.pixelor`).
///
/// A downloaded template is NOT a ZIP any more. It is the template's ZIP
/// payload (project.json, assets/, fonts/) encrypted with AES-256-GCM, so the
/// file cannot be opened, extracted or copied out by a file manager or an
/// archive tool. Only [openTemplatePackage] (used by Upload Template) can read it.
///
/// ```
/// offset  size  field
///      0     4  magic "PXLT"
///      4     1  format version (1)
///      5     1  reserved (0)
///      6    16  random salt        -> per-file key = HKDF(appSecret, salt)
///     22    12  random base nonce  -> chunk nonce = base nonce XOR chunk index
///     34     4  plain chunk size (big endian)
///     38     .  chunks, each AES-GCM(plain chunk) + 16 byte tag
/// ```
///
/// Every chunk is authenticated together with the header, its index and a
/// "last chunk" flag, so any change, reordering or cutting-off of the file is
/// detected and the file is refused as damaged.
const String kTemplateMagic = 'PXLT';
const int kTemplateFormatVersion = 1;
const String kTemplateExtension = 'pixelor';

const int _kSalt = 16, _kNonce = 12, _kTag = 16, _kHeader = 38;
const int _kChunk = 1024 * 1024;

/// Why a package could not be opened.
enum TemplatePackageError { notPackage, unsupportedVersion, damaged }

class TemplatePackageException implements Exception {
  const TemplatePackageException(this.error);
  final TemplatePackageError error;
  @override
  String toString() => 'TemplatePackageException($error)';
}

/// true when [bytes] start with the secure template header.
bool isTemplatePackage(Uint8List bytes) {
  if (bytes.length < _kHeader + _kTag) return false;
  for (var i = 0; i < 4; i++) {
    if (bytes[i] != kTemplateMagic.codeUnitAt(i)) return false;
  }
  return true;
}

/// Encrypts [payload] (a ZIP) in a background isolate.
Future<Uint8List> sealTemplatePackage(Uint8List payload) =>
    compute(_sealSync, <String, dynamic>{'data': payload, 'rnd': _randomBytes(_kSalt + _kNonce)});

/// Decrypts a package in a background isolate. Throws [TemplatePackageException].
Future<Uint8List> openTemplatePackage(Uint8List package) async {
  final r = await compute(_openSync, package);
  if (r is Uint8List) return r;
  throw TemplatePackageException(TemplatePackageError.values[r as int]);
}

/// Synchronous versions (tests).
Uint8List sealTemplatePackageSync(Uint8List payload, {Uint8List? random}) =>
    _sealSync(<String, dynamic>{'data': payload, 'rnd': random ?? _randomBytes(_kSalt + _kNonce)});

Uint8List openTemplatePackageSync(Uint8List package) {
  final r = _openSync(package);
  if (r is Uint8List) return r;
  throw TemplatePackageException(TemplatePackageError.values[r as int]);
}

// ---------------------------------------------------------------- internals

Uint8List _randomBytes(int n) {
  final r = math.Random.secure();
  return Uint8List.fromList(List<int>.generate(n, (_) => r.nextInt(256)));
}

// The application secret is never stored as one piece: it is the XOR of two
// arrays, so it does not show up as a plain string / constant in the binary.
// Build the release with `--obfuscate --split-debug-info` (see docs) and
// replace both arrays (random 32 bytes each) with your own before publishing.
const List<int> _a = [
  0x20, 0x8f, 0xe9, 0x0e, 0x58, 0x55, 0x88, 0x1f, 0x0c, 0x65, 0xc3, 0x4e, 0x1e, 0x9b, 0xa2, 0xc7,
  0x2d, 0xea, 0x5a, 0x9d, 0xd5, 0x94, 0xbc, 0x55, 0xa7, 0x4f, 0x16, 0xc8, 0x57, 0xab, 0x22, 0xb5,
];
const List<int> _b = [
  0x78, 0x58, 0xf9, 0x9b, 0x70, 0xb1, 0xa9, 0x01, 0x03, 0xb0, 0xd5, 0xed, 0xf7, 0x24, 0xae, 0x2e,
  0x66, 0x9a, 0xfd, 0xb4, 0xb0, 0x36, 0x89, 0x14, 0x43, 0x9a, 0x8b, 0x27, 0x89, 0xe7, 0x9b, 0x4f,
];

Uint8List _fileKey(Uint8List salt) {
  final secret = Uint8List(32);
  for (var i = 0; i < 32; i++) {
    secret[i] = _a[i] ^ _b[i];
  }
  final hkdf = HKDFKeyDerivator(SHA256Digest())
    ..init(HkdfParameters(secret, 32, salt, Uint8List.fromList('pixelor-template-v1'.codeUnits)));
  final out = Uint8List(32);
  hkdf.deriveKey(null, 0, out, 0);
  return out;
}

Uint8List _chunkNonce(Uint8List base, int index) {
  final n = Uint8List.fromList(base);
  for (var i = 0; i < 4; i++) {
    n[_kNonce - 1 - i] ^= (index >> (8 * i)) & 0xFF;
  }
  return n;
}

Uint8List _aad(Uint8List header, int index, bool last) {
  final a = Uint8List(_kHeader + 5)..setRange(0, _kHeader, header);
  for (var i = 0; i < 4; i++) {
    a[_kHeader + i] = (index >> (8 * (3 - i))) & 0xFF;
  }
  a[_kHeader + 4] = last ? 1 : 0;
  return a;
}

Uint8List _gcm(bool encrypt, Uint8List key, Uint8List nonce, Uint8List aad, Uint8List data) {
  final c = GCMBlockCipher(AESEngine())..init(encrypt, AEADParameters(KeyParameter(key), _kTag * 8, nonce, aad));
  return c.process(data);
}

Uint8List _sealSync(Map<String, dynamic> a) {
  final data = a['data'] as Uint8List;
  final rnd = a['rnd'] as Uint8List;
  final salt = Uint8List.sublistView(rnd, 0, _kSalt);
  final nonce = Uint8List.sublistView(rnd, _kSalt, _kSalt + _kNonce);

  final header = Uint8List(_kHeader);
  for (var i = 0; i < 4; i++) {
    header[i] = kTemplateMagic.codeUnitAt(i);
  }
  header[4] = kTemplateFormatVersion;
  header.setRange(6, 6 + _kSalt, salt);
  header.setRange(6 + _kSalt, 6 + _kSalt + _kNonce, nonce);
  for (var i = 0; i < 4; i++) {
    header[34 + i] = (_kChunk >> (8 * (3 - i))) & 0xFF;
  }

  final key = _fileKey(salt);
  final out = BytesBuilder(copy: false)..add(header);
  final count = data.isEmpty ? 1 : (data.length + _kChunk - 1) ~/ _kChunk;
  for (var i = 0; i < count; i++) {
    final from = i * _kChunk;
    final to = math.min(from + _kChunk, data.length);
    final plain = Uint8List.sublistView(data, from, to);
    out.add(_gcm(true, key, _chunkNonce(nonce, i), _aad(header, i, i == count - 1), plain));
  }
  return out.takeBytes();
}

/// Returns the decrypted bytes, or the index of a [TemplatePackageError].
Object _openSync(Uint8List pkg) {
  if (!isTemplatePackage(pkg)) return TemplatePackageError.notPackage.index;
  if (pkg[4] != kTemplateFormatVersion) return TemplatePackageError.unsupportedVersion.index;
  final header = Uint8List.sublistView(pkg, 0, _kHeader);
  final salt = Uint8List.sublistView(pkg, 6, 6 + _kSalt);
  final nonce = Uint8List.sublistView(pkg, 6 + _kSalt, 6 + _kSalt + _kNonce);
  final chunk = (pkg[34] << 24) | (pkg[35] << 16) | (pkg[36] << 8) | pkg[37];
  if (chunk != _kChunk) return TemplatePackageError.damaged.index;

  final key = _fileKey(salt);
  final body = pkg.length - _kHeader;
  final full = chunk + _kTag;
  // Number of chunks: all full ones, plus a last (possibly shorter) one.
  final count = (body + full - 1) ~/ full;
  if (count < 1) return TemplatePackageError.damaged.index;
  final out = BytesBuilder(copy: false);
  try {
    for (var i = 0; i < count; i++) {
      final from = _kHeader + i * full;
      final to = math.min(from + full, pkg.length);
      if (to - from < _kTag) return TemplatePackageError.damaged.index;
      final enc = Uint8List.sublistView(pkg, from, to);
      out.add(_gcm(false, key, _chunkNonce(nonce, i), _aad(header, i, i == count - 1), enc));
    }
  } catch (_) {
    return TemplatePackageError.damaged.index;
  }
  return out.takeBytes();
}
