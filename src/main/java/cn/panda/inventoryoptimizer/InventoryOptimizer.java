package cn.panda.inventoryoptimizer;

import cn.panda.inventoryoptimizer.command.OptimizeCommand;
import cn.panda.inventoryoptimizer.data.DataManager;
import cn.panda.inventoryoptimizer.listener.InventoryListener;
import cn.panda.inventoryoptimizer.gui.MenuListener;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Objects;

public final class InventoryOptimizer extends JavaPlugin {
    public static final String PERMISSION = "inventoryoptimizer.optimize";

    private DataManager profiles;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        Settings settings = Settings.read(getConfig());
        profiles = new DataManager(this);
        InventoryService inventory = new InventoryService(this, profiles, settings);
        getServer().getPluginManager().registerEvents(new InventoryListener(profiles, inventory), this);
        getServer().getPluginManager().registerEvents(new MenuListener(this), this);
        var optimize = Objects.requireNonNull(getCommand("optimize"));
        optimize.setExecutor(new OptimizeCommand(profiles, inventory, settings));
        getServer().getOnlinePlayers().forEach(player -> profiles.get(player.getUniqueId()));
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
