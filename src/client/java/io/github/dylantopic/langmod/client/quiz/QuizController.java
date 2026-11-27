package io.github.dylantopic.langmod.client.quiz;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;

import net.fabricmc.fabric.api.event.client.player.ClientPlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;

import io.github.dylantopic.langmod.LangMod;
import io.github.dylantopic.langmod.LangModConfig;
import io.github.dylantopic.langmod.client.ChallengeController;
import io.github.dylantopic.langmod.client.ClientChallenge;
import io.github.dylantopic.langmod.client.MicTest;
import io.github.dylantopic.langmod.client.audio.MicCapture;
import io.github.dylantopic.langmod.client.speech.SpeechService;
import io.github.dylantopic.langmod.client.voice.Pronouncer;
import io.github.dylantopic.langmod.core.audio.Vad;
import io.github.dylantopic.langmod.core.lang.Language;
import io.github.dylantopic.langmod.core.talk.Activity;
import io.github.dylantopic.langmod.core.talk.ActivityQuizzes;
import io.github.dylantopic.langmod.core.talk.Quiz;
import io.github.dylantopic.langmod.core.talk.QuizCheck;
import io.github.dylantopic.langmod.core.talk.VillagerTalk;

/**
 * "Quiz me while I play": notices what the player is doing (chopping a tree, mining, fighting,
 * fishing, swimming, riding, the rain starting...), asks about it in the language being learned
 * ("What are you doing?") and listens for the answer said out loud ("I am gathering wood.").
 * Nothing is at stake: a wrong answer shows what was heard and which key words were missing, and
 * the answer is said out loud; after three tries, or when time runs out, the quiz just ends.
 *
 * <p>All of it runs on the player's side, so it works on any server. Item challenges come first:
 * no quiz starts during one, and one starting ends the quiz. Quizzes wait while a screen is open,
 * and come at most every {@link LangModConfig#quizIntervalSeconds}, the same one at most every
 * five minutes. Only touched on the render thread.
 */
public final class QuizController {
	private static final QuizController INSTANCE = new QuizController();
	/** How long a quiz waits for an answer (the clock stops while speaking, checking or hearing it). */
	public static final int ANSWER_TICKS = 20 * 20;
	public static final int MAX_ATTEMPTS = 3;
	/** How long the result stays on screen. */
	public static final int RESULT_TICKS = 60;
	/** The same activity (and ore, monster or vehicle) is not asked about again for this long. */
	private static final int REPEAT_TICKS = 20 * 60 * 5;
	/** No quiz in the first seconds after joining a world. */
	private static final int JOIN_DELAY_TICKS = 20 * 15;
	/** Pause after a wrong answer before listening again, so the result can be read. */
	private static final int RESUME_DELAY_TICKS = 15;
	/** Placing this many blocks within a minute is building. */
	private static final int BUILDING_BLOCKS = 12;
	private static final Set<String> FARM_ANIMALS = Set.of("cow", "pig", "chicken", "sheep", "rabbit", "mooshroom", "goat");

	public enum State {
		/** Watching what the player does. */
		IDLE,
		/** A question is on screen, waiting for the answer. */
		ASKING,
		/** The result is on screen. */
		RESULT
	}

	public enum Outcome {
		CORRECT,
		/** Three wrong answers. */
		WRONG,
		TIME_UP
	}

	private State state = State.IDLE;
	private Language language;
	private Quiz quiz;
	private int quizId;
	private int remainingTicks;
	private int attempts;
	private QuizCheck lastCheck;
	private String lastHeard;
	private String note = "";
	private Outcome outcome;
	private int resultTicks;
	private int resumeIn;
	private boolean checking;
	private boolean saidAnswer;
	private MicCapture mic;
	/** Game tests submit clips directly instead of using a microphone. */
	private boolean useMicrophone = true;

	/** Client ticks since joining the world. */
	private long tick;
	private long nextQuizTick = JOIN_DELAY_TICKS;
	private final Map<String, Long> askedAt = new HashMap<>();
	private final Map<Activity, Integer> variants = new HashMap<>();

	// What the player has been doing, for the activities noticed by watching rather than by an event.
	private int waterTicks;
	private int rideTicks;
	private boolean hungerArmed = true;
	private int sleepTicks;
	private ResourceKey<Level> dimension;
	private boolean enteredNether;
	private boolean rainingHere;
	private boolean rainStarted;
	private final ArrayDeque<Long> placements = new ArrayDeque<>();

	private QuizController() {
	}

	public static QuizController get() {
		return INSTANCE;
	}

	/** Listens for what the player does. Every listener lets the action go ahead. */
	public static void register() {
		QuizController quizzes = get();
		ClientPlayerBlockBreakEvents.AFTER.register((level, player, pos, blockState) -> quizzes.onBlockBroken(blockState));
		AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
			if (level.isClientSide()) {
				quizzes.onAttack(entity);
			}

			return InteractionResult.PASS;
		});
		UseItemCallback.EVENT.register((player, level, hand) -> {
			if (level.isClientSide()) {
				quizzes.onUseItem(player.getItemInHand(hand));
			}

			return InteractionResult.PASS;
		});
		UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
			if (level.isClientSide()) {
				quizzes.onUseBlock(player.getItemInHand(hand), level.getBlockState(hit.getBlockPos()));
			}

			return InteractionResult.PASS;
		});
	}

	// --- What the player does --------------------------------------------------------------

	public void onBlockBroken(BlockState block) {
		if (block.is(BlockTags.LOGS)) {
			offer(Activity.WOOD, "");
		} else if (block.is(BlockTags.COAL_ORES)) {
			offer(Activity.ORE, "coal");
		} else if (block.is(BlockTags.IRON_ORES)) {
			offer(Activity.ORE, "iron");
		} else if (block.is(BlockTags.COPPER_ORES)) {
			offer(Activity.ORE, "copper");
		} else if (block.is(BlockTags.GOLD_ORES)) {
			offer(Activity.ORE, "gold");
		} else if (block.is(BlockTags.REDSTONE_ORES)) {
			offer(Activity.ORE, "redstone");
		} else if (block.is(BlockTags.LAPIS_ORES)) {
			offer(Activity.ORE, "lapis");
		} else if (block.is(BlockTags.DIAMOND_ORES)) {
			offer(Activity.ORE, "diamond");
		} else if (block.is(BlockTags.EMERALD_ORES)) {
			offer(Activity.ORE, "emerald");
		} else if (block.is(BlockTags.BASE_STONE_OVERWORLD) || block.is(Blocks.COBBLESTONE)) {
			offer(Activity.STONE, "");
		} else if (block.getBlock() instanceof CropBlock crop && crop.isMaxAge(block)) {
			offer(Activity.FARMING, "");
		} else if (block.is(BlockTags.DIRT) || block.is(BlockTags.SAND) || block.is(Blocks.GRAVEL) || block.is(Blocks.CLAY)) {
			offer(Activity.DIGGING, "");
		}
	}

	public void onAttack(Entity entity) {
		String id = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).getPath();
		String monster = switch (id) {
			case "zombie", "husk", "drowned", "zombie_villager" -> "zombie";
			case "skeleton", "stray", "bogged", "wither_skeleton" -> "skeleton";
			case "spider", "cave_spider" -> "spider";
			case "creeper", "enderman", "slime", "witch" -> id;
			default -> entity.getType().getCategory() == MobCategory.MONSTER ? "monster" : null;
		};

		if (monster != null) {
			offer(Activity.FIGHTING, monster);
		} else if (FARM_ANIMALS.contains(id)) {
			offer(Activity.HUNTING, "");
		}
	}

	public void onUseItem(ItemStack stack) {
		LocalPlayer player = Minecraft.getInstance().player;

		if (stack.is(Items.FISHING_ROD)) {
			offer(Activity.FISHING, "");
		} else if (stack.has(DataComponents.FOOD) && player != null && player.getFoodData().needsFood()) {
			offer(Activity.EATING, "");
		}
	}

	public void onUseBlock(ItemStack stack, BlockState target) {
		if (stack.is(ItemTags.HOES) && target.is(BlockTags.DIRT)) {
			offer(Activity.FARMING, "");
		} else if (stack.getItem() instanceof BlockItem) {
			placements.addLast(tick);

			while (!placements.isEmpty() && tick - placements.peekFirst() > 20 * 60) {
				placements.pollFirst();
			}

			if (placements.size() >= BUILDING_BLOCKS && offer(Activity.BUILDING, "")) {
				placements.clear();
			}
		}
	}

	/** Watches what is not an event (swimming, riding, hunger, sleep, the Nether, rain) and runs the quiz. */
	public void tick(Minecraft minecraft) {
		tick++;
		LocalPlayer player = minecraft.player;

		if (player == null || minecraft.level == null) {
			return;
		}

		if (tick % 10 == 0) {
			watch(minecraft, player);
		}

		if (state == State.RESULT && --resultTicks <= 0) {
			state = State.IDLE;
		}

		if (state != State.ASKING) {
			return;
		}

		// Item challenges come first.
		if (ClientChallenge.get().active() != null) {
			cancel();
			return;
		}

		boolean screen = minecraft.screen != null;
		boolean hearing = Pronouncer.get().busy();

		if (resumeIn > 0) {
			resumeIn--;
		}

		if (mic != null) {
			mic.setPaused(screen || checking || hearing || resumeIn > 0);
		}

		boolean speaking = mic != null && mic.inSpeech();

		if (!screen && !checking && !hearing && !speaking && resumeIn == 0 && --remainingTicks <= 0) {
			finish(Outcome.TIME_UP);
		}
	}

	private void watch(Minecraft minecraft, LocalPlayer player) {
		waterTicks = player.isInWater() && !player.isPassenger() ? waterTicks + 10 : 0;

		if (waterTicks >= 60) {
			offer(Activity.SWIMMING, "");
		}

		String vehicle = player.getVehicle() == null ? null : vehicle(player.getVehicle());
		rideTicks = vehicle != null ? rideTicks + 10 : 0;

		if (rideTicks >= 60) {
			offer(Activity.RIDING, vehicle);
		}

		int food = player.getFoodData().getFoodLevel();

		if (food > 10) {
			hungerArmed = true;
		} else if (food <= 6 && hungerArmed && offer(Activity.HUNGRY, "")) {
			hungerArmed = false;
		}

		if (player.isSleeping()) {
			sleepTicks += 10;
		} else {
			// Slept long enough for the night to pass (a full sleep is 100 ticks).
			if (sleepTicks >= 90) {
				offer(Activity.WAKING_UP, "");
			}

			sleepTicks = 0;
		}

		ResourceKey<Level> now = minecraft.level.dimension();

		if (dimension != null && now != dimension) {
			enteredNether = now == Level.NETHER;
		}

		dimension = now;

		if (enteredNether && (now != Level.NETHER || offer(Activity.NETHER, ""))) {
			enteredNether = false;
		}

		boolean raining = minecraft.level.isRainingAt(player.blockPosition().above());

		if (raining && !rainingHere) {
			rainStarted = true;
		}

		rainingHere = raining;

		if (rainStarted && (!raining || offer(Activity.RAIN, ""))) {
			rainStarted = false;
		}
	}

	/** "horse", "boat" or "minecart" for what can be ridden and talked about, else null. */
	private static String vehicle(Entity vehicle) {
		String id = BuiltInRegistries.ENTITY_TYPE.getKey(vehicle.getType()).getPath();

		if (id.contains("boat") || id.contains("raft")) {
			return "boat";
		}

		if (id.contains("minecart")) {
			return "minecart";
		}

		return Set.of("horse", "donkey", "mule", "camel", "skeleton_horse", "zombie_horse").contains(id) ? "horse" : null;
	}

	// --- The quiz ---------------------------------------------------------------------------

	/** Starts a quiz about the activity if quizzes are on and now is a good moment. Returns whether it did. */
	public boolean offer(Activity activity, String detail) {
		Minecraft minecraft = Minecraft.getInstance();
		LangModConfig config = LangModConfig.get();
		Language current = config.languageEnum();
		String key = activity + ":" + detail;
		Long asked = askedAt.get(key);

		if (!config.enabled || !config.activityQuizzes || !ActivityQuizzes.supports(current) || state == State.ASKING || tick < nextQuizTick
				|| (asked != null && tick - asked < REPEAT_TICKS) || minecraft.screen != null || minecraft.player == null || !minecraft.player.isAlive()
				|| ClientChallenge.get().active() != null || ClientChallenge.get().ended() != null || MicTest.current() != null
				|| !SpeechService.get().ready() || !ChallengeController.get().micAvailable()) {
			return false;
		}

		int variant = variants.merge(activity, 1, Integer::sum) - 1;
		language = current;
		quiz = ActivityQuizzes.quiz(language, activity, detail, variant);
		quizId++;
		state = State.ASKING;
		remainingTicks = ANSWER_TICKS;
		attempts = 0;
		lastCheck = null;
		lastHeard = null;
		note = "";
		outcome = null;
		checking = false;
		saidAnswer = false;
		resumeIn = 0;
		askedAt.put(key, tick);

		if (useMicrophone) {
			try {
				mic = MicCapture.open(config.micDevice, vadConfig(), listener(quizId));
			} catch (Exception e) {
				LangMod.LOGGER.warn("No microphone for the quiz: {}", e.getMessage());
				note = "Microphone problem: " + e.getMessage();
				finish(Outcome.TIME_UP);
			}
		}

		return true;
	}

	/** Ends a quiz without a result (an item challenge started, or the player left). */
	public void cancel() {
		closeMic();

		if (state == State.ASKING) {
			state = State.IDLE;
			nextQuizTick = tick + intervalTicks();
		}
	}

	/** Forgets everything (joining or leaving a world). */
	public void reset() {
		cancel();
		state = State.IDLE;
		quiz = null;
		tick = 0;
		nextQuizTick = JOIN_DELAY_TICKS;
		askedAt.clear();
		dimension = null;
		enteredNether = false;
		rainingHere = false;
		rainStarted = false;
		placements.clear();
	}

	/** The H key: says the answer of the quiz on screen. Returns false if there is none. */
	public boolean hearAgain() {
		if (state == State.IDLE || quiz == null) {
			return false;
		}

		Pronouncer.get().sayText(language, quiz.answer().text());
		return true;
	}

	private void onClip(int id, float[] samples) {
		if (id != quizId || state != State.ASKING || checking) {
			return;
		}

		checking = true;

		if (mic != null) {
			mic.setPaused(true);
		}

		LangModConfig config = LangModConfig.get();
		String prompt = config.promptBiasing(language) ? quiz.answer().text() : quiz.question().text();
		SpeechService.get().transcribeWithPrompt(samples, language, prompt).whenComplete((transcript, error) -> Minecraft.getInstance().execute(() -> {
			if (id != quizId || state != State.ASKING) {
				return; // the quiz ended meanwhile
			}

			checking = false;

			if (error != null || VillagerTalk.isNoise(language, transcript.text())) {
				note = "Didn't catch that. Say it again!";
				resumeIn = RESUME_DELAY_TICKS;
				return;
			}

			answer(transcript.text());
		}));
	}

	private void answer(String heard) {
		lastHeard = heard.strip();
		lastCheck = ActivityQuizzes.check(language, quiz, heard);
		note = "";
		LangMod.LOGGER.info("LANGMOD-QUIZ {} '{}': heard '{}' -> {}", quiz.activity(), quiz.answer().text(), lastHeard,
				lastCheck.correct() ? "correct" : "missing " + lastCheck.missing());

		if (lastCheck.correct()) {
			finish(Outcome.CORRECT);
			return;
		}

		attempts++;
		resumeIn = RESUME_DELAY_TICKS;
		sayAnswer();

		if (attempts >= MAX_ATTEMPTS) {
			finish(Outcome.WRONG);
		}
	}

	private void finish(Outcome result) {
		closeMic();
		outcome = result;
		state = State.RESULT;
		resultTicks = RESULT_TICKS;
		nextQuizTick = tick + intervalTicks();
		Minecraft minecraft = Minecraft.getInstance();

		if (result == Outcome.CORRECT && minecraft.player != null && minecraft.level != null) {
			minecraft.level.playLocalSound(minecraft.player.getX(), minecraft.player.getY(), minecraft.player.getZ(), SoundEvents.EXPERIENCE_ORB_PICKUP,
					SoundSource.PLAYERS, 0.6f, 1.3f, false);
		} else if (result == Outcome.TIME_UP) {
			sayAnswer();
		}
	}

	/** After a mistake or when time runs out: the answer, out loud, once (H says it again). */
	private void sayAnswer() {
		if (LangModConfig.get().sayNameWhenWrong && !saidAnswer) {
			saidAnswer = true;
			Pronouncer.get().sayText(language, quiz.answer().text());
		}
	}

	private int intervalTicks() {
		return LangModConfig.get().quizIntervalSeconds * 20;
	}

	/** Like an item's, but a sentence is longer and learners pause to think. */
	private static Vad.Config vadConfig() {
		LangModConfig config = LangModConfig.get();
		return new Vad.Config((float) config.vadThresholdDb, Math.max(config.vadSilenceMs, 1000), Math.max(config.vadMaxClipMs, 10_000),
				config.vadMinSpeechMs);
	}

	private MicCapture.Listener listener(int id) {
		Minecraft minecraft = Minecraft.getInstance();
		return new MicCapture.Listener() {
			@Override
			public void onSpeechStart() {
			}

			@Override
			public void onClip(float[] samples) {
				minecraft.execute(() -> QuizController.this.onClip(id, samples));
			}

			@Override
			public void onError(String message) {
				minecraft.execute(() -> {
					if (id == quizId && state == State.ASKING) {
						note = "Microphone problem: " + message;
						finish(Outcome.TIME_UP);
					}
				});
			}
		};
	}

	private void closeMic() {
		if (mic != null) {
			mic.close();
			mic = null;
		}
	}

	// --- For the popup and the game test ------------------------------------------------------

	public State state() {
		return state;
	}

	/** The quiz on screen (asking or showing its result), or null. */
	public Quiz quiz() {
		return state == State.IDLE ? null : quiz;
	}

	public Language language() {
		return language;
	}

	public int remainingTicks() {
		return remainingTicks;
	}

	public int attempts() {
		return attempts;
	}

	/** The check of the last answer, or null before one. */
	public QuizCheck lastCheck() {
		return lastCheck;
	}

	public String lastHeard() {
		return lastHeard;
	}

	/** A short message about the last try ("Didn't catch that"), or empty. */
	public String note() {
		return note;
	}

	public Outcome outcome() {
		return outcome;
	}

	public boolean checking() {
		return checking;
	}

	public MicCapture mic() {
		return mic;
	}

	public int resultTicks() {
		return resultTicks;
	}

	public void setUseMicrophoneForTesting(boolean useMicrophone) {
		this.useMicrophone = useMicrophone;
	}

	/** Lets the next quiz start at once (game tests). */
	public void readyForTesting() {
		nextQuizTick = 0;
		askedAt.clear();
		tick = Math.max(tick, JOIN_DELAY_TICKS);

		if (state == State.RESULT) {
			state = State.IDLE;
		}
	}

	/** Answers the quiz on screen as if the microphone had heard a clip (game tests). */
	public void submitClipForTesting(float[] samples) {
		onClip(quizId, samples);
	}
}
