"""核对 Android 插件 APK 引用的非平台类和构造方法均由宿主 APK 提供。

插件 DEX 从宿主类加载器解析外部类型。R8 重命名参数类型后，原类仍存在，
插件调用原签名却会抛出 NoSuchMethodError。用法：
    python3 scripts/check-android-plugin-linkage.py <宿主.apk> <插件.apk>...
存在缺失的类或构造方法时列出并以退出码 1 结束。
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


def dex_symbols(data):
    """读取类型、构造方法引用及其实际定义，保留完整 DEX 方法描述符。"""
    string_count, string_offset, type_count, type_offset = struct.unpack_from('<IIII', data, 56)
    _, proto_offset, _, _, method_count, method_offset = struct.unpack_from('<IIIIII', data, 72)
    class_count, class_offset = struct.unpack_from('<II', data, 96)

    def string(index):
        offset = struct.unpack_from('<I', data, string_offset + 4 * index)[0]
        _, offset = uleb128(data, offset)
        return data[offset:data.index(0, offset)].decode('utf-8', 'replace')

    strings = [string(i) for i in range(string_count)]
    types = [strings[struct.unpack_from('<I', data, type_offset + 4 * i)[0]] for i in range(type_count)]
    constructors = {}
    for i in range(method_count):
        owner, proto, name = struct.unpack_from('<HHI', data, method_offset + 8 * i)
        if strings[name] != '<init>':
            continue
        _, result, params = struct.unpack_from('<III', data, proto_offset + 12 * proto)
        count = struct.unpack_from('<I', data, params)[0] if params else 0
        args = struct.unpack_from(f'<{count}H', data, params + 4) if count else ()
        signature = '(' + ''.join(types[arg] for arg in args) + ')' + types[result]
        constructors[i] = types[owner], signature

    defined = set()
    defined_ctors = set()
    for i in range(class_count):
        entry = class_offset + 32 * i
        defined.add(types[struct.unpack_from('<I', data, entry)[0]])
        pos = struct.unpack_from('<I', data, entry + 24)[0]
        if not pos:
            continue
        static, pos = uleb128(data, pos)
        instance, pos = uleb128(data, pos)
        direct, pos = uleb128(data, pos)
        _, pos = uleb128(data, pos)
        for _ in range(2 * (static + instance)):
            _, pos = uleb128(data, pos)
        # method_ids 同时包含定义与引用。只有 class_data 的直接方法才能满足外置插件的构造调用。
        index = 0
        for _ in range(direct):
            delta, pos = uleb128(data, pos)
            _, pos = uleb128(data, pos)
            _, pos = uleb128(data, pos)
            index += delta
            if index in constructors:
                defined_ctors.add(constructors[index])
    return set(types), defined, set(constructors.values()), defined_ctors


def apk_symbols(path):
    """合并 APK 所有 DEX 的引用和定义，以便解析跨 DEX 调用。"""
    referenced, defined, constructors, defined_ctors = set(), set(), set(), set()
    with zipfile.ZipFile(path) as apk:
        for name in apk.namelist():
            if name.startswith('classes') and name.endswith('.dex'):
                refs, defs, ctor_refs, ctor_defs = dex_symbols(apk.read(name))
                referenced |= refs
                defined |= defs
                constructors |= ctor_refs
                defined_ctors |= ctor_defs
    if not defined:
        raise SystemExit(f'{path}: 没有 classes*.dex')
    return referenced, defined, constructors, defined_ctors


def main(argv):
    if len(argv) < 3:
        raise SystemExit(__doc__)
    _, host_classes, _, host_constructors = apk_symbols(argv[1])
    failed = False
    for plugin in argv[2:]:
        referenced, defined, constructors, _ = apk_symbols(plugin)
        external = {t for t in referenced - defined if t.startswith('L') and not t.startswith(PLATFORM)}
        missing = external - host_classes
        required = {ctor for ctor in constructors if ctor[0] in external}
        missing_ctors = required - host_constructors
        print(f'{plugin}: {len(external)} host classes, {len(required)} constructors, '
              f'{len(missing)} missing classes, {len(missing_ctors)} missing constructors')
        for name in sorted(missing):
            print(f'  missing {name}')
        for owner, signature in sorted(missing_ctors):
            print(f'  missing {owner}-><init>{signature}')
        failed |= bool(missing or missing_ctors)
    return 1 if failed else 0


if __name__ == '__main__':
    sys.exit(main(sys.argv))
