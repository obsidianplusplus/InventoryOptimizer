package cn.panda.inventoryoptimizer.data;

import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.representer.Representer;

import java.io.Reader;

/** 原始键和值保留 YAML 类型，避免 Bukkit 配置转换先丢掉重复键、空值或非法路径。 */
public final class StrictYaml {
    private StrictYaml() {}

    public static Object load(Reader reader) {
        LoaderOptions options = new LoaderOptions();
        options.setAllowDuplicateKeys(false);
        DumperOptions dumper = new DumperOptions();
        // 兼容不同服务器随附的 SnakeYAML 2.x，构造器与加载器须使用相同的选项。
        return new Yaml(new SafeConstructor(options), new Representer(dumper), dumper, options).load(reader);
    }
}
