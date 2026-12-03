package cn.zjnu.a02.common.db;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.logging.Logger;

import org.h2.store.fs.FilePath;
import org.h2.store.fs.disk.FilePathDisk;

/**
 * 修复部分受限运行环境（如 DSH 沙箱）下 H2 文件库被误判为只读的问题。
 *
 * <p>H2 的 {@code Engine.openSession} 会调用 {@code FilePathDisk.canWrite()}，
 * 后者使用 {@link java.nio.file.Files#isWritable}。在部分沙箱中该方法会返回
 * false，而实际写入（{@link File#canWrite()} / 文件通道）是允许的，导致 H2
 * 在 URL 上自动追加 {@code ACCESS_MODE_DATA=r}，第二次打开数据库即只读。
 *
 * <p>这里把 H2 的默认文件提供者替换为一个只改写 {@code canWrite()} 的
 * {@link FilePathDisk} 子类：判断可写时使用 {@link File#canWrite()}。
 * 正常环境下两者结论一致，因此该替换不改变原有行为；若无法安装则静默回退，
 * 不影响应用启动。
 */
public final class H2FilePathFix {

    private static final Logger LOG = Logger.getLogger(H2FilePathFix.class.getName());

    private H2FilePathFix() {
    }

    public static void install() {
        if (Boolean.getBoolean("a02.h2.file-path-fix.disabled")) {
            return;
        }
        try {
            Field defaultProvider = FilePath.class.getDeclaredField("defaultProvider");
            defaultProvider.setAccessible(true);

            Class<?> unsafeClass = Class.forName("sun.misc.Unsafe");
            Field theUnsafe = unsafeClass.getDeclaredField("theUnsafe");
            theUnsafe.setAccessible(true);
            Object unsafe = theUnsafe.get(null);
            Method staticFieldBase = unsafeClass.getMethod("staticFieldBase", Field.class);
            Method staticFieldOffset = unsafeClass.getMethod("staticFieldOffset", Field.class);
            Method putObject = unsafeClass.getMethod("putObject", Object.class, long.class, Object.class);

            Object base = staticFieldBase.invoke(unsafe, defaultProvider);
            long offset = (Long) staticFieldOffset.invoke(unsafe, defaultProvider);
            putObject.invoke(unsafe, base, offset, new SandboxFilePath());
        } catch (Throwable t) {
            LOG.warning("H2 文件路径补丁未安装，继续使用 H2 默认实现: " + t);
        }
    }

    /** 仅把 canWrite 换成 java.io.File 的判断，其余行为完全沿用 FilePathDisk。 */
    static final class SandboxFilePath extends FilePathDisk {

        @Override
        public FilePathDisk getPath(String name) {
            SandboxFilePath path = new SandboxFilePath();
            path.name = name;
            return path;
        }

        @Override
        public boolean canWrite() {
            return new File(name).canWrite();
        }
    }
}
