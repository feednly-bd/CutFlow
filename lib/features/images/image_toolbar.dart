import 'package:flutter/material.dart';
import '../../core/interfaces/editor_host.dart';
import 'image_controller.dart';
import '../../shared/gallery/gallery_picker.dart';

/// "Import" button on the Elements tab: opens the device's own gallery straight
/// away and adds the ONE picture that was chosen as a new layer.
Future<void> addPhoto(BuildContext context, EditorHost host) async {
  final path = await pickGalleryImage();
  if (path == null) return;
  await ImageController.addImage(host, path);
}
