package cn.panda.inventoryoptimizer;

import cn.panda.inventoryoptimizer.command.OptimizeCommand;
import cn.panda.inventoryoptimizer.data.DataManager;
import cn.panda.inventoryoptimizer.listener.InventoryListener;
import cn.panda.inventoryoptimizer.gui.MenuListener;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.util.Objects;
import java.util.logging.Level;

public final class InventoryOptimizer extends JavaPlugin {
    public static final String PERMISSION = "inventoryoptimizer.optimize";

    private DataManager profiles;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        Settings settings;
        try {
            settings = Settings.read(getDataFolder().toPath().resolve("config.yml"), getLogger()::warning);
        } catch (IOException | RuntimeException failure) {
            getLogger().log(Level.SEVERE, "无法读取 config.yml，已停用背包整理。请检查格式和重复键。", failure);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        profiles = new DataManager(this, settings.learningThreshold());
        InventoryService inventory = new InventoryService(this, profiles, settings);
        getServer().getPluginManager().registerEvents(new InventoryListener(profiles, inventory), this);
        getServer().getPluginManager().registerEvents(new MenuListener(this), this);
        var optimize = Objects.requireNonNull(getCommand("optimize"));
        optimize.setExecutor(new OptimizeCommand(profiles, inventory, settings));
        getServer().getOnlinePlayers().forEach(player -> profiles.join(player.getUniqueId()));
        long interval = settings.saveSeconds() * 20L;
        getServer().getScheduler().runTaskTimer(this, () -> {
            inventory.expireUndo();
            profiles.flush();
        }, interval, interval);
    }

    @Override
    public void onDisable() {
        getServer().getOnlinePlayers().forEach(MenuListener::closeIfOpen);
        if (profiles != null) profiles.close();
    }
}
