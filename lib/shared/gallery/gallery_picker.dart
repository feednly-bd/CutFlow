import 'package:flutter/foundation.dart'
    show kIsWeb, defaultTargetPlatform, TargetPlatform;
import 'package:image_picker/image_picker.dart';
import 'package:image_picker_android/image_picker_android.dart';
import 'package:image_picker_platform_interface/image_picker_platform_interface.dart';

/// THE ONLY way the app picks pictures from the gallery. One picture at a time
/// (there is no multi-select anywhere in the app).
///
/// The picture is chosen in the DEVICE'S OWN gallery picker (on Android the
/// system picker opened with ACTION_GET_CONTENT, so its three-dot menu has
/// "Browse..." and "Settings"). The app has no gallery screen and applies no
/// sorting or ordering of its own: the device decides what is shown and in
/// which order (newest photos first, as in the Gallery app).
///
/// The app declares NO photo / video read permission (READ_MEDIA_IMAGES,
/// READ_EXTERNAL_STORAGE): the system picker hands the app only the one
/// picture the user chose, so Google Play's Photo and Video permissions
/// declaration is not needed.
///
/// Returns the path of the chosen picture, or null when cancelled.
Future<String?> pickGalleryImage() async {
  _useSystemPicker();
  try {
    final f = await ImagePicker().pickImage(source: ImageSource.gallery);
    return f?.path;
  } catch (_) {
    return null;
  }
}

/// Android: open the picture chooser through ACTION_GET_CONTENT (image/*),
/// NOT through the restricted ACTION_PICK_IMAGES Photo Picker. On Android 13+
/// the system answers it with the same Photos picker, but its three-dot menu
/// then offers "Browse..." (the file browser) and "Settings". The restricted
/// Photo Picker has no "Browse..." entry.
void _useSystemPicker() {
  if (kIsWeb || defaultTargetPlatform != TargetPlatform.android) return;
  final impl = ImagePickerPlatform.instance;
  if (impl is ImagePickerAndroid) impl.useAndroidPhotoPicker = false;
}

/// Several pictures at once (Collage frames), same system gallery picker.
Future<List<String>> pickGalleryImages() async {
  _useSystemPicker();
  try {
    final fs = await ImagePicker().pickMultiImage();
    return [for (final f in fs) f.path];
  } catch (_) {
    return const [];
  }
}
