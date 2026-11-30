import com.android.tools.smali.dexlib2.DexFileFactory;
import com.android.tools.smali.dexlib2.Opcode;
import com.android.tools.smali.dexlib2.iface.Method;
import com.android.tools.smali.dexlib2.iface.instruction.Instruction;
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction21c;
import com.android.tools.smali.dexlib2.iface.reference.StringReference;
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef;
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod;
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation;
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction21c;
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference;
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableStringReference;
import com.android.tools.smali.dexlib2.writer.io.MemoryDataStore;
import com.android.tools.smali.dexlib2.writer.pool.DexPool;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

class PatchShareAuthority {
    private static final ImmutableMethodReference SHARE = new ImmutableMethodReference(
            "Lcom/corrodinggames/rts/zx/appFramework/d;", "a", List.of("Landroid/app/Activity;", "Ljava/io/File;"), "V");
    private static final String ORIGINAL = "com.corrodinggames.rts.zx.fileProvider";

    public static void main(String[] args) throws IOException {
        var dex = DexFileFactory.loadDexFile(args[0], null);
        var pool = new DexPool(dex.getOpcodes());
        int methods = 0;
        for (var cls : dex.getClasses()) {
            if (!SHARE.getDefiningClass().equals(cls.getType())) {
                pool.internClass(cls);
                continue;
            }
            var members = new ArrayList<Method>();
            for (var method : cls.getMethods()) {
                if (SHARE.equals(method)) {
                    members.add(patch(method, args[2]));
                    methods++;
                } else {
                    members.add(method);
                }
            }
            pool.internClass(new ImmutableClassDef(cls.getType(), cls.getAccessFlags(), cls.getSuperclass(),
                    cls.getInterfaces(), cls.getSourceFile(), cls.getAnnotations(), cls.getFields(), members));
        }
        if (methods != 1) throw new IOException("Expected one share method, found " + methods);
        var result = new MemoryDataStore();
        pool.writeTo(result);
        Files.write(Path.of(args[1]), result.getData());
    }

    private static Method patch(Method method, String authority) throws IOException {
        var body = method.getImplementation();
        var instructions = new ArrayList<Instruction>();
        int matches = 0;
        for (var insn : body.getInstructions()) {
            // 只替换正式版分享分支的常量，保留寄存器、指令宽度及 demo 分支。
            if (insn.getOpcode() == Opcode.CONST_STRING && insn instanceof Instruction21c load
                    && ((StringReference) load.getReference()).getString().equals(ORIGINAL)) {
                instructions.add(new ImmutableInstruction21c(load.getOpcode(), load.getRegisterA(),
                        new ImmutableStringReference(authority)));
                matches++;
            } else {
                instructions.add(insn);
            }
        }
        if (matches != 1) throw new IOException("Expected one matching const-string in " + SHARE + ", found " + matches);
        var patched = new ImmutableMethodImplementation(body.getRegisterCount(), instructions, body.getTryBlocks(), body.getDebugItems());
        return new ImmutableMethod(method.getDefiningClass(), method.getName(), method.getParameters(), method.getReturnType(),
                method.getAccessFlags(), method.getAnnotations(), method.getHiddenApiRestrictions(), patched);
    }
}
