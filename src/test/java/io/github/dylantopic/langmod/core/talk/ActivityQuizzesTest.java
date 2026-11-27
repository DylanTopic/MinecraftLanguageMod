package io.github.dylantopic.langmod.core.talk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import io.github.dylantopic.langmod.core.lang.Language;

class ActivityQuizzesTest {
	private static final List<String> DETAILS = List.of("", "coal", "iron", "copper", "gold", "redstone", "lapis", "diamond", "emerald", "zombie",
			"skeleton", "spider", "creeper", "enderman", "slime", "witch", "horse", "boat", "minecart");

	private static Quiz quiz(Language language, Activity activity, String detail) {
		return ActivityQuizzes.quiz(language, activity, detail, 0);
	}

	private static boolean right(Language language, Activity activity, String detail, String said) {
		return ActivityQuizzes.check(language, quiz(language, activity, detail), said).correct();
	}

	@Test
	void theExampleFromTheIdea() {
		Quiz english = quiz(Language.ENGLISH, Activity.WOOD, "");
		assertEquals("What are you doing?", english.question().text());
		assertEquals("I am gathering wood.", english.answer().text());
		assertNull(english.answer().translation(), "no translation of English");
		Quiz korean = quiz(Language.KOREAN, Activity.WOOD, "");
		assertEquals("뭐 하고 있어요?", korean.question().text());
		assertEquals("나무를 모으고 있어요.", korean.answer().text());
		assertEquals("I am gathering wood.", korean.answer().translation());
		assertEquals("What are you doing?", korean.question().translation());
	}

	@Test
	void everyAnswerAnswersItsOwnQuiz() {
		for (Language language : List.of(Language.ENGLISH, Language.KOREAN)) {
			for (Activity activity : Activity.values()) {
				for (String detail : DETAILS) {
					for (int variant = 0; variant < 2; variant++) {
						Quiz quiz = ActivityQuizzes.quiz(language, activity, detail, variant);
						QuizCheck check = ActivityQuizzes.check(language, quiz, quiz.answer().text());
						assertTrue(check.correct(), language + " " + activity + " " + detail + ": " + quiz.answer().text() + " missing " + check.missing());
						assertFalse(quiz.keyWords().isEmpty(), activity + " has key words");
						assertFalse(ActivityQuizzes.check(language, quiz, "").correct(), "silence is not an answer");
					}
				}
			}
		}
	}

	@Test
	void englishAnswersNeedNotBeExact() {
		assertTrue(right(Language.ENGLISH, Activity.WOOD, "", "I'm gathering wood"));
		assertTrue(right(Language.ENGLISH, Activity.WOOD, "", "Chopping some logs."), "another way to say it");
		assertTrue(right(Language.ENGLISH, Activity.RAIN, "", "It's raining!"));
		assertTrue(right(Language.ENGLISH, Activity.ORE, "diamond", "I found diamonds!"));
		assertTrue(right(Language.ENGLISH, Activity.FIGHTING, "creeper", "I'm attacking a creeper"));
		assertTrue(right(Language.ENGLISH, Activity.RIDING, "boat", "I'm in a boat."));
		assertTrue(right(Language.ENGLISH, Activity.WAKING_UP, "", "I slept really well."));
	}

	@Test
	void englishAnswersNeedTheKeyWords() {
		QuizCheck stone = ActivityQuizzes.check(Language.ENGLISH, quiz(Language.ENGLISH, Activity.WOOD, ""), "I am gathering stone.");
		assertFalse(stone.correct());
		assertEquals(List.of("wood"), stone.missing());
		QuizCheck sunny = ActivityQuizzes.check(Language.ENGLISH, quiz(Language.ENGLISH, Activity.RAIN, ""), "It is sunny.");
		assertEquals(List.of("raining"), sunny.missing());
		assertFalse(right(Language.ENGLISH, Activity.ORE, "diamond", "I found iron!"), "the wrong ore");
		assertFalse(right(Language.ENGLISH, Activity.FIGHTING, "zombie", "I am fighting a skeleton!"), "the wrong monster");
		assertFalse(right(Language.ENGLISH, Activity.NETHER, "", "I am in the Nether."), "both sentences count");
		assertFalse(right(Language.ENGLISH, Activity.RAIN, "", "Thank you for watching. Raining."), "speech recognition noise");
	}

	@Test
	void koreanAnswersNeedNotBeExact() {
		assertTrue(right(Language.KOREAN, Activity.WOOD, "", "나무 모으고 있어요"), "no particle");
		assertTrue(right(Language.KOREAN, Activity.WOOD, "", "나무를베고있어요"), "no spaces, and the other verb");
		assertTrue(right(Language.KOREAN, Activity.HUNGRY, "", "배가 고파요"));
		assertTrue(right(Language.KOREAN, Activity.RAIN, "", "비가 많이 와요."));
		assertTrue(right(Language.KOREAN, Activity.ORE, "diamond", "다이아 찾았어요!"));
		assertTrue(right(Language.KOREAN, Activity.RIDING, "boat", "배를 타고 있어요"), "배 is a boat too");
	}

	@Test
	void koreanAnswersNeedTheKeyWords() {
		QuizCheck stone = ActivityQuizzes.check(Language.KOREAN, quiz(Language.KOREAN, Activity.WOOD, ""), "돌을 모으고 있어요.");
		assertFalse(stone.correct());
		assertEquals(List.of("나무"), stone.missing());
		QuizCheck noVerb = ActivityQuizzes.check(Language.KOREAN, quiz(Language.KOREAN, Activity.DIGGING, ""), "땅이요");
		assertEquals(List.of("파고"), noVerb.missing());
		assertFalse(right(Language.KOREAN, Activity.FIGHTING, "zombie", "거미와 싸우고 있어요"), "the wrong monster");
		assertFalse(right(Language.KOREAN, Activity.RIDING, "horse", "말해요"), "말 alone is not riding");
	}

	@Test
	void koreanParticlesFollowTheWord() {
		assertEquals("철을 찾았어요!", quiz(Language.KOREAN, Activity.ORE, "iron").answer().text());
		assertEquals("다이아몬드를 찾았어요!", quiz(Language.KOREAN, Activity.ORE, "diamond").answer().text());
		assertEquals("스켈레톤과 싸우고 있어요!", quiz(Language.KOREAN, Activity.FIGHTING, "skeleton").answer().text());
		assertEquals("좀비와 싸우고 있어요!", quiz(Language.KOREAN, Activity.FIGHTING, "zombie").answer().text());
		assertEquals("I found an emerald!", quiz(Language.ENGLISH, Activity.ORE, "emerald").answer().text());
		assertEquals("I am fighting a monster!", quiz(Language.ENGLISH, Activity.FIGHTING, "pillager").answer().text(), "other monsters");
	}

	@Test
	void variantsTakeTurns() {
		assertEquals("I am cutting down a tree.", ActivityQuizzes.quiz(Language.ENGLISH, Activity.WOOD, "", 1).answer().text());
		assertEquals("I am gathering wood.", ActivityQuizzes.quiz(Language.ENGLISH, Activity.WOOD, "", 2).answer().text());
		assertEquals(List.of("cutting", "tree"),
				ActivityQuizzes.check(Language.ENGLISH, ActivityQuizzes.quiz(Language.ENGLISH, Activity.WOOD, "", 1), "Hello").missing());
	}

	@Test
	void languages() {
		assertTrue(ActivityQuizzes.supports(Language.KOREAN));
		assertTrue(ActivityQuizzes.supports(Language.ENGLISH));
		assertFalse(ActivityQuizzes.supports(Language.JAPANESE));
		assertThrows(IllegalArgumentException.class, () -> quiz(Language.SPANISH, Activity.WOOD, ""));
	}
}
