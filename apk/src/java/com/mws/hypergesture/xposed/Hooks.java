package com.mws.hypergesture.xposed;

import java.lang.reflect.Executable;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;
import com.mws.hypergesture.rt.HLog;

/**
 * 装 hook 时唯一允许的写法：先试，失败就记一笔，不抛。
 *
 * <p>API 102 的拦截是「链」：想改参数就 {@code chain.proceed(newArgs)}，否则
 * {@code chain.proceed()} 原样放行。拦截体自己负责在 {@code proceed} 之后把改写包在
 * try/catch 里 —— 改写失败就返回原厂结果，不把宿主进程带崩。
 */
public final class Hooks {

    /** 拦截体。返回值即该方法的返回值。 */
    public interface Body {
        Object intercept(XposedInterface.Chain chain) throws Throwable;
    }

    private final XposedModule module;
    private int installed;
    private int skipped;
    private int failed;

    public Hooks(XposedModule module) {
        this.module = module;
    }

    /** 挂一个成员。id 用于「同一方法上换实现」，它必须有意义且稳定。 */
    public boolean hook(Executable e, String id, String label, final Body body) {
        if (e == null) {
            skipped++;
            HLog.w("跳过 " + label + "：成员不存在");
            return false;
        }
        try {
            module.hook(e).setId(id).intercept(new XposedInterface.Hooker() {
                @Override
                public Object intercept(XposedInterface.Chain chain) throws Throwable {
                    try {
                        return body.intercept(chain);
                    } catch (Throwable t) {
                        failed++;
                        if (failed <= 3) {
                            HLog.e("拦截体异常（第 " + failed + " 次）：" + chain.getExecutable(), t);
                        }
                        throw t;
                    }
                }
            });
            installed++;
            HLog.i("已挂 " + label);
            return true;
        } catch (Throwable t) {
            skipped++;
            HLog.e("挂 " + label + " 失败", t);
            return false;
        }
    }

    public String report() {
        return "hook 成功 " + installed + "，跳过 " + skipped + "，拦截体异常 " + failed;
    }
}
