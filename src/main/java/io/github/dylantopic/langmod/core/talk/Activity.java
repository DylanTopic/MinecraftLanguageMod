package io.github.dylantopic.langmod.core.talk;

/** What the player is doing, as far as the game can tell; each one has a quiz ({@link ActivityQuizzes}). */
public enum Activity {
	/** Breaking logs. */
	WOOD,
	/** Breaking stone. */
	STONE,
	/** Breaking an ore; the detail says which ({@code coal}, {@code iron}, {@code diamond}...). */
	ORE,
	/** Breaking dirt, sand or gravel. */
	DIGGING,
	/** Harvesting grown crops or tilling with a hoe. */
	FARMING,
	/** Hitting a monster; the detail says which ({@code zombie}, {@code creeper}..., or {@code monster}). */
	FIGHTING,
	/** Hitting a farm animal. */
	HUNTING,
	/** Casting a fishing rod. */
	FISHING,
	/** Starting to eat. */
	EATING,
	/** The hunger bar is low. */
	HUNGRY,
	/** In water for a while. */
	SWIMMING,
	/** Riding; the detail says what ({@code horse}, {@code boat}, {@code minecart}). */
	RIDING,
	/** Placing many blocks in a short time. */
	BUILDING,
	/** Waking up after sleeping through the night. */
	WAKING_UP,
	/** Arriving in the Nether. */
	NETHER,
	/** Rain starting where the player is. */
	RAIN
}
