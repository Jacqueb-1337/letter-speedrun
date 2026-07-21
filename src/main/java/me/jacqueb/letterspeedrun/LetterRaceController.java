package me.jacqueb.letterspeedrun;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/** Server-owned round state. It works identically in an integrated or dedicated server. */
public final class LetterRaceController {
    private enum Phase { IDLE, ROULETTE, READY, COUNTDOWN, RUNNING, FINISHED }
    private enum EnvironmentMode { NEARBY, UNRESTRICTED }

    private static final int ROULETTE_TICKS = 140;
    private static final int READY_TICKS = 60;
    private static final int COUNTDOWN_TICKS = 40;
    private static final Set<String> HARD_EXCLUSIONS = Set.of(
        "air", "bedrock", "budding_amethyst", "command_block", "chain_command_block", "repeating_command_block",
        "debug_stick", "barrier", "light", "structure_block", "structure_void", "jigsaw", "end_portal_frame",
        "end_portal", "nether_portal", "spawner", "trial_spawner", "vault", "reinforced_deepslate", "farmland",
        "dirt_path", "fire", "soul_fire", "water", "lava", "petrified_oak_slab", "player_head", "knowledge_book",
        "bundle", "experience_bottle", "pitcher_pod", "potion", "splash_potion", "lingering_potion", "tipped_arrow",
        "filled_map", "ominous_trial_key", "trial_key", "ancient_debris", "netherite_scrap", "netherite_ingot",
        "netherite_upgrade_smithing_template", "elytra", "dragon_egg", "dragon_breath", "nether_star", "beacon",
        "conduit", "heart_of_the_sea", "nautilus_shell", "recovery_compass", "echo_shard", "disc_fragment_5",
        "trident", "totem_of_undying", "heavy_core", "mace", "creaking_heart", "shulker_shell"
    );
    private static final Set<String> SIMPLE_NETHER = Set.of(
        "netherrack", "quartz", "glowstone", "glowstone_dust", "magma_block", "basalt", "smooth_basalt",
        "polished_basalt", "blackstone", "polished_blackstone", "crimson_fungus", "warped_fungus", "crimson_roots",
        "warped_roots", "crimson_stem", "warped_stem", "stripped_crimson_stem", "stripped_warped_stem"
    );

    private final Set<UUID> participants = new HashSet<>();
    private final Map<UUID, StartPosition> startingPositions = new HashMap<>();
    private final Map<UUID, Map<Item, Integer>> startingLetterItemCounts = new HashMap<>();
    private final Random random = new Random();
    private Phase phase = Phase.IDLE;
    private EnvironmentMode environmentMode = EnvironmentMode.NEARBY;
    private long phaseStartTick;
    private long raceStartTick;
    private char letter;
    private List<Item> pool = List.of();
    private List<Character> rouletteLetters = List.of();
    private List<Character> rouletteSequence = List.of();
    private int lastRouletteSlot = -1;

    public void setParticipating(ServerPlayer player, boolean participating) {
        if (phase == Phase.ROULETTE || phase == Phase.READY || phase == Phase.COUNTDOWN || phase == Phase.RUNNING) {
            player.sendSystemMessage(Component.literal("The current race is already underway."));
            return;
        }
        if (participating) {
            if (participants.add(player.getUUID())) {
                broadcast(player.level().getServer(), Component.literal("§e" + player.getName().getString() + " §fhas joined Letter Speedrun."));
            } else {
                player.sendSystemMessage(Component.literal("You have already joined Letter Speedrun."));
            }
        } else {
            if (participants.remove(player.getUUID())) {
                broadcast(player.level().getServer(), Component.literal("§e" + player.getName().getString() + " §fhas left Letter Speedrun."));
            } else {
                player.sendSystemMessage(Component.literal("You are not in Letter Speedrun."));
            }
        }
        refreshCommandTrees(player.level().getServer());
    }

    public void setEnvironmentMode(net.minecraft.commands.CommandSourceStack source, String value) {
        if (phase == Phase.ROULETTE || phase == Phase.READY || phase == Phase.COUNTDOWN || phase == Phase.RUNNING) {
            source.sendFailure(Component.literal("Change settings between rounds."));
            return;
        }
        if (value.equalsIgnoreCase("nearby")) environmentMode = EnvironmentMode.NEARBY;
        else if (value.equalsIgnoreCase("unrestricted")) environmentMode = EnvironmentMode.UNRESTRICTED;
        else {
            source.sendFailure(Component.literal("Environment mode must be nearby or unrestricted."));
            return;
        }
        source.sendSuccess(() -> settings(), true);
    }

    public Component settings() {
        return Component.literal("Letter Speedrun settings: environment=" + environmentMode.name().toLowerCase(Locale.ROOT)
            + " (" + (environmentMode == EnvironmentMode.NEARBY ? "Worldly nearby detection" : "Worldly unrestricted pool") + ")");
    }

    public Component status() {
        return Component.literal("Letter Speedrun: " + phase.name().toLowerCase(Locale.ROOT) + ", participants=" + participants.size()
            + (phase == Phase.READY || phase == Phase.COUNTDOWN || phase == Phase.RUNNING ? ", letter=" + letter : ""));
    }

    public boolean isLocked(ServerPlayer player) {
        return (phase == Phase.ROULETTE || phase == Phase.READY || phase == Phase.COUNTDOWN) && participants.contains(player.getUUID());
    }

    public boolean isParticipant(ServerPlayer player) {
        return participants.contains(player.getUUID());
    }

    public boolean isRoundUnderway() {
        return phase == Phase.ROULETTE || phase == Phase.READY || phase == Phase.COUNTDOWN || phase == Phase.RUNNING;
    }

    public void start(net.minecraft.commands.CommandSourceStack source) {
        if (phase == Phase.ROULETTE || phase == Phase.READY || phase == Phase.COUNTDOWN || phase == Phase.RUNNING) {
            source.sendFailure(Component.literal("A race is already underway."));
            return;
        }
        MinecraftServer server = source.getServer();
        List<ServerPlayer> racers = onlineParticipants(server);
        if (racers.isEmpty()) {
            source.sendFailure(Component.literal("At least one player must use /letterspeedrun join first."));
            return;
        }
        ServerLevel level = racers.getFirst().level();
        pool = worldlyPool(level, racers.getFirst().blockPosition());
        rouletteLetters = availableLetters(pool);
        letter = rouletteLetters.isEmpty() ? 0 : rouletteLetters.get(random.nextInt(rouletteLetters.size()));
        if (letter == 0) {
            source.sendFailure(Component.literal("No valid letter targets were available."));
            return;
        }
        startingPositions.clear();
        startingLetterItemCounts.clear();
        for (ServerPlayer racer : racers) {
            startingPositions.put(racer.getUUID(), StartPosition.of(racer));
            startingLetterItemCounts.put(racer.getUUID(), letterItemCounts(racer));
        }
        rouletteSequence = rouletteSequence(rouletteLetters, letter);
        lastRouletteSlot = -1;
        phase = Phase.ROULETTE;
        phaseStartTick = server.getTickCount();
        broadcast(server, Component.literal("LETTER SPEEDRUN: selecting from " + rouletteLetters.size() + " eligible letters. " + settings().getString()));
        refreshCommandTrees(server);
    }

    public void cancel(net.minecraft.commands.CommandSourceStack source) {
        if (!isRoundUnderway()) {
            source.sendFailure(Component.literal("There is no active race."));
            return;
        }
        List<ServerPlayer> racers = onlineParticipants(source.getServer());
        clearRoundState();
        clearTitles(racers);
        syncStoplight(racers, "dismiss");
        for (ServerPlayer racer : racers) racer.sendOverlayMessage(Component.empty());
        broadcast(source.getServer(), Component.literal("Letter Speedrun cancelled."));
        refreshCommandTrees(source.getServer());
    }

    private void clearRoundState() {
        phase = Phase.IDLE;
        phaseStartTick = 0;
        raceStartTick = 0;
        letter = 0;
        pool = List.of();
        rouletteLetters = List.of();
        rouletteSequence = List.of();
        lastRouletteSlot = -1;
        startingPositions.clear();
        startingLetterItemCounts.clear();
    }

    public void tick(MinecraftServer server) {
        if (phase == Phase.IDLE || phase == Phase.FINISHED) return;
        List<ServerPlayer> racers = onlineParticipants(server);
        if (racers.isEmpty()) { phase = Phase.IDLE; return; }
        long now = server.getTickCount();
        if (phase == Phase.ROULETTE) {
            lockRacers(racers);
            long elapsed = now - phaseStartTick;
            int slot = rouletteSlot(elapsed);
            title(racers, rouletteDisplay(slot), "§7Selecting eligible letter...");
            if (slot != lastRouletteSlot) {
                lastRouletteSlot = slot;
                for (ServerPlayer racer : racers) playFor(racer, SoundEvents.UI_BUTTON_CLICK.value(), 0.45F, 1.0F);
            }
            if (elapsed >= ROULETTE_TICKS) {
                for (ServerPlayer racer : racers) playFor(racer, SoundEvents.EXPERIENCE_ORB_PICKUP, 0.9F, 1.15F);
                broadcast(server, Component.literal("§6Roulette picked: §e" + letter));
                phase = Phase.READY;
                phaseStartTick = now;
                clearTitles(racers);
                syncStoplight(racers, "empty");
            }
            return;
        }
        if (phase == Phase.READY) {
            lockRacers(racers);
            long elapsed = now - phaseStartTick;
            if (elapsed >= READY_TICKS) {
                phase = Phase.COUNTDOWN;
                // The countdown branch runs on the next server tick. Start its clock one tick
                // ahead so that first branch sees elapsed == 0 and emits the red light/note.
                phaseStartTick = now + 1;
            }
            return;
        }
        if (phase == Phase.COUNTDOWN) {
            lockRacers(racers);
            long elapsed = now - phaseStartTick;
            if (elapsed == 0) {
                syncStoplight(racers, "red");
                for (ServerPlayer racer : racers) playFor(racer, SoundEvents.NOTE_BLOCK_PLING.value(), 0.8F, 1.0F);
            }
            if (elapsed == 20) {
                syncStoplight(racers, "yellow");
                for (ServerPlayer racer : racers) playFor(racer, SoundEvents.NOTE_BLOCK_PLING.value(), 0.8F, 1.0F);
            }
            if (elapsed >= COUNTDOWN_TICKS) {
                phase = Phase.RUNNING;
                raceStartTick = now;
                syncStoplight(racers, "green");
                for (ServerPlayer racer : racers) playFor(racer, SoundEvents.EXPERIENCE_ORB_PICKUP, 1.1F, 1.55F);
            }
            return;
        }
        for (ServerPlayer racer : racers) {
            ItemStack winning = findWinningStack(racer);
            if (!winning.isEmpty()) {
                finish(server, racer, winning, now - raceStartTick);
                return;
            }
        }
        long ticks = now - raceStartTick;
        String timer = String.format(Locale.ROOT, "§f%c  §e%.2fs", letter, ticks / 20.0D);
        for (ServerPlayer racer : racers) racer.sendOverlayMessage(Component.literal(timer));
    }

    private void finish(MinecraftServer server, ServerPlayer winner, ItemStack stack, long ticks) {
        phase = Phase.FINISHED;
        String itemName = stack.getHoverName().getString();
        String message = "§6" + winner.getName().getString() + " wins! §f" + itemName + " §7in §e" + String.format(Locale.ROOT, "%.2f", ticks / 20.0D) + "s";
        List<ServerPlayer> racers = onlineParticipants(server);
        title(racers, "§6WINNER: " + winner.getName().getString(), "§f" + itemName + " §7- §e" + String.format(Locale.ROOT, "%.2f", ticks / 20.0D) + "s");
        broadcast(server, Component.literal(message));
        for (ServerPlayer racer : racers) {
            if (racer.getUUID().equals(winner.getUUID())) playFor(racer, SoundEvents.FIREWORK_ROCKET_LARGE_BLAST, 1.25F, 1.0F);
            else playFor(racer, SoundEvents.ENDER_DRAGON_GROWL, 0.8F, 0.85F);
        }
        winner.level().createFireworks(winner.getX(), winner.getY() + 1.0D, winner.getZ(), 0.0D, 0.6D, 0.0D, List.of());
        startingPositions.clear();
        startingLetterItemCounts.clear();
        refreshCommandTrees(server);
    }

    private ItemStack findWinningStack(ServerPlayer player) {
        Map<Item, Integer> baseline = startingLetterItemCounts.getOrDefault(player.getUUID(), Map.of());
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (!stack.isEmpty() && itemBeginsWithLetter(stack.getItem(), letter)
                && countItem(player, stack.getItem()) > baseline.getOrDefault(stack.getItem(), 0)) return stack;
        }
        return ItemStack.EMPTY;
    }

    private Map<Item, Integer> letterItemCounts(ServerPlayer player) {
        Map<Item, Integer> result = new HashMap<>();
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (!stack.isEmpty() && itemBeginsWithLetter(stack.getItem(), letter)) {
                result.merge(stack.getItem(), stack.getCount(), Integer::sum);
            }
        }
        return Map.copyOf(result);
    }

    private int countItem(ServerPlayer player, Item item) {
        int count = 0;
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (stack.getItem() == item) count += stack.getCount();
        }
        return count;
    }

    private void lockRacers(Collection<ServerPlayer> racers) {
        for (ServerPlayer racer : racers) {
            StartPosition start = startingPositions.get(racer.getUUID());
            if (start != null && racer.distanceToSqr(start.x, start.y, start.z) > 0.0025D) {
                racer.teleportTo(start.x, start.y, start.z);
            }
            racer.setDeltaMovement(0.0D, 0.0D, 0.0D);
            racer.fallDistance = 0.0F;
        }
    }

    private List<ServerPlayer> onlineParticipants(MinecraftServer server) {
        return server.getPlayerList().getPlayers().stream().filter(player -> participants.contains(player.getUUID())).toList();
    }

    private void broadcast(MinecraftServer server, Component message) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) player.sendSystemMessage(message);
    }

    private void refreshCommandTrees(MinecraftServer server) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            server.getCommands().sendCommands(player);
        }
    }

    private void title(Collection<ServerPlayer> players, String title, String subtitle) {
        for (ServerPlayer player : players) {
            player.connection.send(new net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket(2, 20, 8));
            player.connection.send(new net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket(Component.literal(title)));
            player.connection.send(new net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket(Component.literal(subtitle)));
        }
    }

    private void clearTitles(Collection<ServerPlayer> players) {
        for (ServerPlayer player : players) {
            player.connection.send(new net.minecraft.network.protocol.game.ClientboundClearTitlesPacket(true));
        }
    }

    private void playFor(ServerPlayer player, net.minecraft.sounds.SoundEvent sound, float volume, float pitch) {
        player.connection.send(new net.minecraft.network.protocol.game.ClientboundSoundPacket(
            BuiltInRegistries.SOUND_EVENT.wrapAsHolder(sound), SoundSource.PLAYERS,
            player.getX(), player.getY(), player.getZ(), volume, pitch, random.nextLong()));
    }

    private void syncStoplight(Collection<ServerPlayer> players, String state) {
        for (ServerPlayer player : players) {
            if (ServerPlayNetworking.canSend(player, StoplightPayload.TYPE)) ServerPlayNetworking.send(player, new StoplightPayload(state));
        }
    }

    private String stoplightGraphic(String red, String firstYellow, String secondYellow, String green) {
        // Four individually framed lamps; inactive lamps remain dark until their phase lights.
        return "§8╔═" + red + "■§8═╗ ╔═" + firstYellow + "■§8═╗ ╔═" + secondYellow + "■§8═╗ ╔═" + green + "■§8═╗";
    }

    private char chooseAvailableLetter(List<Item> candidates) {
        List<Character> available = availableLetters(candidates);
        return available.isEmpty() ? 0 : available.get(random.nextInt(available.size()));
    }

    private List<Character> availableLetters(List<Item> candidates) {
        List<Character> available = new ArrayList<>();
        for (char candidate = 'A'; candidate <= 'Z'; candidate++) {
            final char test = candidate;
            if (candidates.stream().anyMatch(item -> itemBeginsWithLetter(item, test))) available.add(candidate);
        }
        return List.copyOf(available);
    }

    private List<Character> rouletteSequence(List<Character> eligible, char outcome) {
        List<Character> sequence = new ArrayList<>();
        int cycles = 4 + random.nextInt(3);
        for (int i = 0; i < cycles * eligible.size(); i++) sequence.add(eligible.get(random.nextInt(eligible.size())));
        sequence.add(outcome);
        return List.copyOf(sequence);
    }

    private int rouletteSlot(long elapsed) {
        if (rouletteSequence.isEmpty()) return 0;
        double t = Math.min(1.0D, elapsed / (double) ROULETTE_TICKS);
        // Rapid quadratic launch, then a long quadratic brake toward the known server-selected result.
        double eased = t < 0.15D ? 0.15D * Math.pow(t / 0.15D, 2.0D) : 0.15D + 0.85D * (1.0D - Math.pow(1.0D - (t - 0.15D) / 0.85D, 2.0D));
        return Math.min(rouletteSequence.size() - 1, (int) Math.floor(eased * rouletteSequence.size()));
    }

    private String rouletteDisplay(int slot) {
        StringBuilder display = new StringBuilder("§7");
        for (int i = -3; i <= 3; i++) {
            int index = Math.floorMod(slot + i, rouletteSequence.size());
            char value = rouletteSequence.get(index);
            display.append(i == 0 ? "§e§l[ " + value + " ]§r§7" : "  " + value);
        }
        return display.toString();
    }

    private boolean itemBeginsWithLetter(Item item, char initial) {
        String path = BuiltInRegistries.ITEM.getKey(item).getPath();
        return !path.isEmpty() && Character.toUpperCase(path.charAt(0)) == Character.toUpperCase(initial);
    }

    private List<Item> worldlyPool(ServerLevel level, BlockPos origin) {
        Environment environment = environmentMode == EnvironmentMode.UNRESTRICTED ? Environment.ALL : Environment.nearby(level, origin);
        List<Item> result = new ArrayList<>();
        for (Item item : BuiltInRegistries.ITEM) {
            if (item == Items.AIR) continue;
            var id = BuiltInRegistries.ITEM.getKey(item);
            if (!id.getNamespace().equals("minecraft")) continue;
            String path = id.getPath().toLowerCase(Locale.ROOT);
            if (isWorldlyAllowed(path, environment)) result.add(item);
        }
        return List.copyOf(result);
    }

    private boolean isWorldlyAllowed(String path, Environment environment) {
        if (HARD_EXCLUSIONS.contains(path) || path.matches("^(exposed|weathered|oxidized|waxed_exposed|waxed_weathered|waxed_oxidized)_.*")) return false;
        boolean netherName = containsAny(path, "nether", "crimson", "warped", "soul", "magma", "blaze", "ghast", "basalt", "blackstone", "netherrack", "glowstone", "shroomlight", "quartz", "weeping_vines", "twisting_vines");
        if (netherName && (!environment.netherGateway || !SIMPLE_NETHER.contains(path))) return false;
        if (containsAny(path, "end_stone", "chorus", "purpur", "dragon", "shulker") || path.startsWith("end_")) return false;
        if (path.endsWith("_ore") || (path.startsWith("raw_") && path.endsWith("_block")) || path.startsWith("infested_")) return false;
        if ((!environment.warmOcean && path.contains("coral")) || (!environment.ocean && (path.contains("prismarine") || path.equals("sea_lantern")))) return false;
        if (Set.of("sponge", "wet_sponge", "ice", "packed_ice", "blue_ice", "turtle_egg", "sniffer_egg").contains(path)) return false;
        if ((!environment.cherryGrove && path.contains("cherry")) || (!environment.paleGarden && containsAny(path, "pale_oak", "pale_moss", "eyeblossom", "resin")) || (!environment.mangroveSwamp && path.contains("mangrove")) || (!environment.jungle && path.contains("jungle")) || (!environment.bambooJungle && path.contains("bamboo"))) return false;
        if (containsAny(path, "bee", "honey", "netherite", "waxed_", "horse_armor", "shulker_box", "music_disc", "banner_pattern", "smithing_template", "command_block", "structure_block", "structure_void", "debug_stick", "barrier", "jigsaw", "template", "pottery_sherd") || path.endsWith("_head") || path.endsWith("_skull") || path.endsWith("_spawn_egg")) return false;
        return true;
    }

    private static boolean containsAny(String value, String... needles) {
        for (String needle : needles) if (value.contains(needle)) return true;
        return false;
    }

    private record StartPosition(double x, double y, double z) {
        static StartPosition of(ServerPlayer player) { return new StartPosition(player.getX(), player.getY(), player.getZ()); }
    }

    private record Environment(boolean warmOcean, boolean ocean, boolean netherGateway, boolean cherryGrove, boolean paleGarden, boolean mangroveSwamp, boolean jungle, boolean bambooJungle) {
        static final Environment ALL = new Environment(true, true, true, true, true, true, true, true);
        static Environment nearby(ServerLevel level, BlockPos origin) {
            boolean warmOcean = false, ocean = false, nether = level.dimension() == Level.NETHER, cherry = false, pale = false, mangrove = false, jungle = false, bamboo = false;
            int[][] offsets = {{0,0},{250,0},{-250,0},{0,250},{0,-250},{500,500},{500,-500},{-500,500},{-500,-500}};
            for (int[] offset : offsets) {
                String biome = level.getBiome(origin.offset(offset[0], 0, offset[1])).unwrapKey().map(key -> key.identifier().getPath()).orElse("");
                if (biome.equals("warm_ocean")) { warmOcean = true; ocean = true; }
                else if (biome.contains("ocean")) ocean = true;
                if (biome.contains("nether") || biome.contains("basalt") || biome.contains("crimson") || biome.contains("warped")) nether = true;
                if (biome.equals("cherry_grove")) cherry = true;
                if (biome.equals("pale_garden")) pale = true;
                if (biome.equals("mangrove_swamp")) mangrove = true;
                if (biome.contains("jungle")) jungle = true;
                if (biome.equals("bamboo_jungle")) bamboo = true;
            }
            return new Environment(warmOcean, ocean, nether, cherry, pale, mangrove, jungle, bamboo);
        }
    }
}
