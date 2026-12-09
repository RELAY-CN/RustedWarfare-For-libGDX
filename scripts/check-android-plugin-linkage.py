"""核对 Android 插件 APK 引用的非平台类都由宿主 APK 提供。

插件 DEX 以宿主类加载器为父加载器运行；宿主经 R8 裁剪后若缺少插件引用的类，
插件会在首次使用时抛出 NoClassDefFoundError。用法：
    python3 scripts/check-android-plugin-linkage.py <宿主.apk> <插件.apk>...
存在缺失类时列出并以退出码 1 结束。
"""
import struct
import sys
import zipfile

PLATFORM = ('Ljava/', 'Ljavax/', 'Landroid/', 'Ldalvik/', 'Lorg/json/', 'Lorg/w3c/', 'Lorg/xml/',
            'Lorg/apache/http/', 'Lsun/', 'Lcom/android/')


def uleb128(data, offset):
    result = shift = 0
    while True:
        byte = data[offset]
        offset += 1
        result |= (byte & 0x7F) << shift
        shift += 7
        if byte < 0x80:
            return result, offset


def dex_types(data):
    """返回 DEX 引用的全部类型描述符与其中定义的类。"""
    string_count, string_offset, type_count, type_offset = struct.unpack_from('<IIII', data, 56)
    class_count, class_offset = struct.unpack_from('<II', data, 96)

    def string(index):
        offset = struct.unpack_from('<I', data, string_offset + 4 * index)[0]
        _, offset = uleb128(data, offset)
        return data[offset:data.index(0, offset)].decode('utf-8', 'replace')

    types = [string(struct.unpack_from('<I', data, type_offset + 4 * i)[0]) for i in range(type_count)]
    defined = {types[struct.unpack_from('<I', data, class_offset + 32 * i)[0]] for i in range(class_count)}
    return set(types), defined


def apk_types(path):
    referenced, defined = set(), set()
    with zipfile.ZipFile(path) as apk:
        for name in apk.namelist():
            if name.startswith('classes') and name.endswith('.dex'):
                refs, defs = dex_types(apk.read(name))
                referenced |= refs
                defined |= defs
    if not defined:
        raise SystemExit(f'{path}: 没有 classes*.dex')
    return referenced, defined


def main(argv):
    if len(argv) < 3:
        raise SystemExit(__doc__)
    _, host_classes = apk_types(argv[1])
    failed = False
    for plugin in argv[2:]:
        referenced, defined = apk_types(plugin)
        external = sorted(t for t in referenced - defined if t.startswith('L') and not t.startswith(PLATFORM))
        missing = [t for t in external if t not in host_classes]
        print(f'{plugin}: {len(defined)} classes, {len(external)} host references, {len(missing)} missing')
        for name in missing:
            print(f'  missing {name}')
        failed |= bool(missing)
    return 1 if failed else 0


if __name__ == '__main__':
    sys.exit(main(sys.argv))
