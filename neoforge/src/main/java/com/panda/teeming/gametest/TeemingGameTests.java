package com.panda.teeming.gametest;

import com.panda.teeming.TeemingConfig;
import com.panda.teeming.TeemingMod;
import com.panda.teeming.mob.look.LookDef;
import com.panda.teeming.mob.look.Looks;
import com.panda.teeming.roster.RosterStats;
import com.panda.teeming.spawn.TeemingSpawns;
import com.panda.teeming.registry.ModTabs;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.FunctionGameTestInstance;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.TestData;
import net.minecraft.gametest.framework.TestEnvironmentDefinition;
import net.minecraft.locale.Language;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Rotation;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Registration, data and behaviour checks that run on a GameTest server. */
public final class TeemingGameTests {
    private static final DeferredRegister<Consumer<GameTestHelper>> FUNCTIONS =
            DeferredRegister.create(Registries.TEST_FUNCTION, TeemingMod.MODID);
    private static final Identifier ARENA = TeemingMod.id("test_arena");
    /** An empty box 100 wide, 48 high and 44 deep, open to the sky (written by the arena generator). */
    private static final Identifier WIDE_ARENA = TeemingMod.id("test_arena_wide");
    /** Ticks a test may run before it fails; most finish well inside this. */
    private static final int DEFAULT_TICKS = 100;
    private static final Map<String, Integer> TIME_LIMITS = new HashMap<>();
    private static final Set<String> WIDE = new HashSet<>();

    static {
        FUNCTIONS.register("mod_loaded", () -> TeemingGameTests::modLoaded);
        FUNCTIONS.register("lang_coverage", () -> TeemingGameTests::langCoverage);
        FUNCTIONS.register("looks_loaded", () -> TeemingGameTests::looksLoaded);
        FUNCTIONS.register("spawns_resolve", () -> TeemingGameTests::spawnsResolve);
        FUNCTIONS.register("looks_built", () -> TeemingGameTests::looksBuilt);
        FUNCTIONS.register("spawn_caps", () -> TeemingGameTests::spawnCaps);
        FUNCTIONS.register("spawn_caps_config", () -> TeemingGameTests::spawnCapsConfig);
        FUNCTIONS.register("balance_xp_bands", () -> TeemingGameTests::xpBands);
        SpawnTests.register((name, test) -> FUNCTIONS.register(name, () -> test));
        SpawnEggTests.register((name, test) -> FUNCTIONS.register(name, () -> test));
        FieldGuideTests.register((name, test) -> FUNCTIONS.register(name, () -> test));
        TrophyTests.register((name, test) -> FUNCTIONS.register(name, () -> test));
        AdvancementTests.register((name, test) -> FUNCTIONS.register(name, () -> test));
        MaterialTests.register((name, test) -> FUNCTIONS.register(name, () -> test));
        CharmTests.register((name, test) -> FUNCTIONS.register(name, () -> test));
        EffectTests.register((name, test) -> FUNCTIONS.register(name, () -> test));
        CommandTests.register((name, test) -> FUNCTIONS.register(name, () -> test));
        MobTests.register((name, test) -> FUNCTIONS.register(name, () -> test));
    }

    private TeemingGameTests() {}

    /**
     * A spawner-placed outer End mob's biome tag: the four outer End biomes, and beyond them only End biomes, which a
     * biome mod's End biomes reach through {@code #teeming:modded_end}. That tag also takes vanilla's main island; the
     * spawner's rules keep these mobs off it by position, so a biome on the tag is not a place the mob spawns.
     */
    public static void assertOuterEndTag(GameTestHelper helper, String mob) {
        var biomes = helper.getLevel().registryAccess().lookupOrThrow(Registries.BIOME);
        var tag = biomes.get(TeemingSpawns.tag(mob));
        helper.assertTrue(tag.isPresent(), "its biome tag is present");
        for (String outer : List.of("end_highlands", "end_midlands", "end_barrens", "small_end_islands")) {
            var key = ResourceKey.create(Registries.BIOME, Identifier.withDefaultNamespace(outer));
            helper.assertTrue(tag.get().contains(biomes.getOrThrow(key)), "its biome tag holds " + outer);
        }
        var end = biomes.get(BiomeTags.IS_END);
        for (Holder<Biome> b : tag.get()) {
            helper.assertTrue(end.isPresent() && end.get().contains(b), "its biome tag holds only End biomes, not " + b.getRegisteredName());
        }
    }

    /**
     * The biomes of this world the mob's own spawn modifiers ({@code spawns/<mob>} and {@code spawns/<mob>/...}) place it
     * in: where it spawns from the biome lists. An outer End list mob's tag also holds {@code #teeming:modded_end}, and
     * with it every vanilla End biome, so its home is read from the modifiers, which leave the vanilla ones out of that
     * part, and not from the tag.
     */
    public static List<Holder<Biome>> spawnBiomes(GameTestHelper helper, String mob) {
        var access = helper.getLevel().registryAccess();
        var modifiers = access.lookupOrThrow(net.neoforged.neoforge.registries.NeoForgeRegistries.Keys.BIOME_MODIFIERS);
        List<net.neoforged.neoforge.common.world.BiomeModifiers.AddSpawnsBiomeModifier> own = new ArrayList<>();
        modifiers.listElements().forEach(ref -> {
            Identifier id = ref.key().identifier();
            String path = id.getPath();
            if (id.getNamespace().equals(TeemingMod.MODID) && (path.equals("spawns/" + mob) || path.startsWith("spawns/" + mob + "/"))
                    && ref.value() instanceof net.neoforged.neoforge.common.world.BiomeModifiers.AddSpawnsBiomeModifier add)
                own.add(add);
        });
        List<Holder<Biome>> out = new ArrayList<>();
        access.lookupOrThrow(Registries.BIOME).listElements().forEach(biome -> {
            if (own.stream().anyMatch(add -> add.biomes().contains(biome))) out.add(biome);
        });
        return out;
    }

    /**
     * Gives one test longer than the default 100 ticks, for mechanics that need it (a cooldown timed through to the
     * next attack, two shots 40 ticks apart). Call it next to the test's registration.
     */
    public static void timeLimit(String name, int ticks) {
        TIME_LIMITS.put(name, ticks);
    }

    /**
     * Stands one test in the wide arena with no roof, for a test that builds far past a 12-block arena. Everything it
     * builds stays inside the arena's chunks, which the test server keeps ticking: chunks a test forces fresh far away
     * may not tick their mobs for hundreds of ticks in a full run.
     */
    public static void wide(String name) {
        WIDE.add(name);
    }

    public static void register(IEventBus modBus) {
        FUNCTIONS.register(modBus);
        modBus.addListener(TeemingGameTests::registerTests);
    }

    /**
     * Test names to run, as comma-separated prefixes from the {@code teeming.gametests} system property (for example
     * {@code chorus_grazer_,spawn_}); empty or unset runs every test.
     */
    private static final java.util.List<String> ONLY = java.util.Arrays.stream(System.getProperty("teeming.gametests", "").split(","))
            .map(String::trim).filter(prefix -> !prefix.isEmpty()).toList();

    private static void registerTests(RegisterGameTestsEvent event) {
        Holder<TestEnvironmentDefinition<?>> env = event.registerEnvironment(TeemingMod.id("default"));
        for (var entry : FUNCTIONS.getEntries()) {
            String name = entry.getId().getPath();
            if (!ONLY.isEmpty() && ONLY.stream().noneMatch(name::startsWith)) continue;
            ResourceKey<Consumer<GameTestHelper>> key = ResourceKey.create(Registries.TEST_FUNCTION, entry.getId());
            int ticks = TIME_LIMITS.getOrDefault(name, DEFAULT_TICKS);
            TestData<Holder<TestEnvironmentDefinition<?>>> data = WIDE.contains(name)
                    ? new TestData<>(env, Level.OVERWORLD, WIDE_ARENA, ticks, 0, true, Rotation.NONE, false, 1, 1, true, 0)
                    : new TestData<>(env, ARENA, ticks, 0, true);
            event.registerTest(key.identifier(), new FunctionGameTestInstance(key, data));
        }
    }

    // ---- tests -------------------------------------------------------------------------------------------------

    /**
     * Every mob's experience against the experience bands: hostiles and neutrals pay 5-10 in the Overworld, 8-15 in the
     * Nether and 10-20 in the End, apex mobs 100; passive creatures pay what vanilla's animals do (1-3), and the
     * Driftsong, a 120-health giant, 10.
     */
    private static void xpBands(GameTestHelper helper) {
        List<String> off = new ArrayList<>();
        for (RosterStats.Entry row : RosterStats.ALL) {
            var type = TeemingSpawns.type(row);
            if (type.isEmpty()) {
                off.add(row.id() + " has no entity type");
                continue;
            }
            var mob = type.get().create(helper.getLevel(), net.minecraft.world.entity.EntitySpawnReason.TRIGGERED);
            if (mob == null) {
                off.add(row.id() + " could not be made");
                continue;
            }
            int xp = mob.getExperienceReward(helper.getLevel(), null);
            int lo, hi;
            if (row.apex()) {
                lo = hi = 100;
            } else if (row.cat() == RosterStats.Cat.CREATURE) {
                lo = 1;
                hi = row.id().equals("driftsong") ? 10 : 3;
            } else {
                lo = switch (row.dim()) { case OVERWORLD -> 5; case NETHER -> 8; case END -> 10; };
                hi = switch (row.dim()) { case OVERWORLD -> 10; case NETHER -> 15; case END -> 20; };
            }
            if (xp < lo || xp > hi) off.add("%s %d outside %d-%d".formatted(row.id(), xp, lo, hi));
            mob.discard();
        }
        helper.assertTrue(off.isEmpty(), "experience off its band: " + off);
        helper.succeed();
    }

    /** The mod's own registrations reached the game's registries. */
    private static void modLoaded(GameTestHelper helper) {
        if (BuiltInRegistries.CREATIVE_MODE_TAB.getOptional(TeemingMod.id("main")).isEmpty()) helper.fail("teeming:main tab missing");
        if (ModTabs.MAIN.get() == null) helper.fail("ModTabs.MAIN did not resolve");
        helper.succeed();
    }

    /** Every name the mod shows has an English translation. */
    private static void langCoverage(GameTestHelper helper) {
        Language lang = Language.getInstance();
        List<String> missing = new ArrayList<>();
        for (String key : List.of("itemGroup.teeming")) {
            if (!lang.has(key)) missing.add(key);
        }
        BuiltInRegistries.ITEM.listElements().forEach(ref -> {
            if (!ref.key().identifier().getNamespace().equals(TeemingMod.MODID)) return;
            String key = ref.value().getDescriptionId();
            if (!lang.has(key)) missing.add(key);
        });
        BuiltInRegistries.BLOCK.listElements().forEach(ref -> {
            if (!ref.key().identifier().getNamespace().equals(TeemingMod.MODID)) return;
            String key = ref.value().getDescriptionId();
            if (!lang.has(key)) missing.add(key);
        });
        BuiltInRegistries.ENTITY_TYPE.listElements().forEach(ref -> {
            if (!ref.key().identifier().getNamespace().equals(TeemingMod.MODID)) return;
            String key = ref.value().getDescriptionId();
            if (!lang.has(key)) missing.add(key);
        });
        // item tags: recipe viewers show their names, and Fabric warns about a tag without one
        helper.getLevel().registryAccess().lookupOrThrow(Registries.ITEM).getTags().forEach(tag -> {
            Identifier id = tag.key().location();
            if (!id.getNamespace().equals(TeemingMod.MODID)) return;
            String key = "tag.item." + id.getNamespace() + "." + id.getPath().replace('/', '.');
            if (!lang.has(key)) missing.add(key);
        });
        helper.getLevel().getServer().getAdvancements().getAllAdvancements().forEach(holder -> {
            if (!holder.id().getNamespace().equals(TeemingMod.MODID)) return;
            holder.value().display().ifPresent(d -> {
                for (var c : List.of(d.title(), d.description())) {
                    if (c.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents t && !lang.has(t.getKey())) missing.add(t.getKey());
                }
            });
        });
        if (!missing.isEmpty()) helper.fail("missing lang keys: " + missing);
        helper.succeed();
    }

    /** Every roster mob's looks loaded from data (177), base first, each with a name. */
    private static void looksLoaded(GameTestHelper helper) {
        Language lang = Language.getInstance();
        List<String> wrong = new ArrayList<>();
        for (RosterStats.Entry mob : RosterStats.ALL) {
            List<LookDef> looks = Looks.of(mob.id());
            List<String> want = mob.secondLook().isEmpty() ? List.of(LookDef.BASE) : List.of(LookDef.BASE, mob.secondLook());
            List<String> got = looks.stream().map(LookDef::id).toList();
            if (!got.equals(want)) wrong.add(mob.id() + " has " + got + ", want " + want);
            for (LookDef look : looks) {
                if (!lang.has("look.teeming." + mob.id() + "." + look.id())) wrong.add("no name for " + mob.id() + "/" + look.id());
                if (look.scale() < 0.5F || look.scale() > 1.5F) wrong.add(mob.id() + "/" + look.id() + " scale " + look.scale());
            }
        }
        if (Looks.count() != 177) wrong.add(Looks.count() + " looks loaded, want 177");
        if (!wrong.isEmpty()) helper.fail(String.join("; ", wrong));
        helper.succeed();
    }

    /**
     * Every mob has a home. Biome-spawned mobs: their tag holds at least one biome of this world; once the mob
     * is registered, its NeoForge biome modifier and placement exist too. Spawner-only mobs: a spawner rule.
     */
    private static void spawnsResolve(GameTestHelper helper) {
        var access = helper.getLevel().registryAccess();
        var biomes = access.lookupOrThrow(Registries.BIOME);
        var modifiers = access.lookupOrThrow(net.neoforged.neoforge.registries.NeoForgeRegistries.Keys.BIOME_MODIFIERS);
        List<String> wrong = new ArrayList<>();
        for (RosterStats.Entry mob : RosterStats.ALL) {
            if (mob.biomeSpawns()) {
                int size = biomes.get(TeemingSpawns.tag(mob.id())).map(set -> set.size()).orElse(0);
                if (size == 0) wrong.add(mob.id() + ": empty biome tag");
            } else if (mob.spawner().isEmpty()) {
                wrong.add(mob.id() + ": no biome spawns and no spawner rule");
            }
            TeemingSpawns.type(mob).ifPresent(type -> {
                if (mob.biomeSpawns() && modifiers.get(ResourceKey.create(net.neoforged.neoforge.registries.NeoForgeRegistries.Keys.BIOME_MODIFIERS,
                        TeemingMod.id("spawns/" + mob.id()))).isEmpty()) wrong.add(mob.id() + ": registered but no biome modifier (add it to roster_data.BUILT)");
                if (net.minecraft.world.entity.SpawnPlacements.getPlacementType(type) == null) wrong.add(mob.id() + ": no placement");
            });
        }
        if (!wrong.isEmpty()) helper.fail(String.join("; ", wrong));
        helper.succeed();
    }

    /**
     * On real mobs: every registered roster mob, in each of its looks, has a texture and a hitbox scaled by the
     * look ({@code bbWidth == width x scale} within 0.02).
     */
    private static void looksBuilt(GameTestHelper helper) {
        List<String> wrong = new ArrayList<>();
        int checked = 0;
        for (RosterStats.Entry row : RosterStats.ALL) {
            var type = TeemingSpawns.type(row).orElse(null);
            if (type == null) continue;
            var mob = helper.spawn(type, new net.minecraft.world.phys.Vec3(5.5, 1, 5.5));
            if (!(mob instanceof com.panda.teeming.mob.TeemingCreature creature)) {
                wrong.add(row.id() + " is not a TeemingCreature");
                continue;
            }
            for (LookDef look : Looks.of(row.id())) {
                creature.core().setLook(look.id(), true);
                float want = row.width() * look.scale();
                if (Math.abs(mob.getBbWidth() - want) > 0.02F) wrong.add(row.id() + "/" + look.id() + " width " + mob.getBbWidth() + ", want " + want);
                String texture = "/assets/teeming/textures/entity/" + row.id() + "/" + look.id() + ".png";
                if (TeemingGameTests.class.getResource(texture) == null) wrong.add("missing " + texture);
                checked++;
            }
            mob.discard();
        }
        if (checked == 0) wrong.add("no registered mob to check");
        if (!wrong.isEmpty()) helper.fail(String.join("; ", wrong));
        helper.succeed();
    }

    /** Local cap: with the cap reached a spawn is refused, one below it is allowed. Counts whatever other tests left nearby. */
    private static void spawnCaps(GameTestHelper helper) {
        RosterStats.Entry row = RosterStats.get("levimoth");
        var type = TeemingSpawns.type(row).orElseThrow();
        var level = helper.getLevel();
        var pos = helper.absolutePos(new net.minecraft.core.BlockPos(5, 1, 5));
        var area = new net.minecraft.world.phys.AABB(pos).inflate(TeemingSpawns.CAP_RADIUS);
        int already = level.getEntitiesOfClass(net.minecraft.world.entity.Mob.class, area, e -> e.getType() == type).size();
        List<net.minecraft.world.entity.Mob> placed = new ArrayList<>();
        for (int i = already; i < TeemingConfig.localCap(); i++) {
            var mob = helper.spawn(type, new net.minecraft.world.phys.Vec3(2.5 + placed.size() * 2, 1, 2.5));
            mob.setNoAi(true);
            placed.add(mob);
        }
        helper.assertTrue(!TeemingSpawns.underCap(row, type, level, pos), TeemingConfig.localCap() + " nearby: another is refused");
        if (placed.isEmpty()) {
            helper.succeed();   // other tests filled the cap already; the refusal is what matters
            return;
        }
        placed.getLast().discard();
        helper.assertTrue(TeemingSpawns.underCap(row, type, level, pos), (TeemingConfig.localCap() - 1) + " nearby: one more may spawn");
        helper.succeed();
    }

    /** The local cap setting: at 1, one Levimoth nearby refuses another; the default comes back after. */
    private static void spawnCapsConfig(GameTestHelper helper) {
        RosterStats.Entry row = RosterStats.get("levimoth");
        var type = TeemingSpawns.type(row).orElseThrow();
        var level = helper.getLevel();
        var pos = helper.absolutePos(new net.minecraft.core.BlockPos(5, 1, 5));
        var mob = helper.spawn(type, new net.minecraft.world.phys.Vec3(2.5, 1, 2.5));
        mob.setNoAi(true);
        boolean[] under = new boolean[1];
        TestConfig.run(c -> c.localCap = 1, () -> under[0] = TeemingSpawns.underCap(row, type, level, pos));
        helper.assertTrue(!under[0], "with the local cap at 1, one nearby refuses another");
        helper.assertTrue(TeemingConfig.localCap() == TeemingConfig.DEFAULT_LOCAL_CAP, "the loader's cap is back: " + TeemingConfig.localCap());
        helper.succeed();
    }
}
