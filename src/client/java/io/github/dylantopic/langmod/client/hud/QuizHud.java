package io.github.dylantopic.langmod.client.hud;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.util.ARGB;

import io.github.dylantopic.langmod.LangModConfig;
import io.github.dylantopic.langmod.client.ClientChallenge;
import io.github.dylantopic.langmod.client.MicTest;
import io.github.dylantopic.langmod.client.audio.MicCapture;
import io.github.dylantopic.langmod.client.quiz.QuizController;
import io.github.dylantopic.langmod.client.voice.Pronouncer;
import io.github.dylantopic.langmod.core.lang.KoreanRomanizer;
import io.github.dylantopic.langmod.core.lang.Language;
import io.github.dylantopic.langmod.core.talk.Quiz;
import io.github.dylantopic.langmod.core.talk.QuizCheck;

/**
 * The quiz popup, where the item popup goes (only one of them shows at a time): the question,
 * the answer to say in large letters with its romanization and translation (as the settings
 * say), the microphone and the countdown, and after a wrong answer what was heard and which key
 * words were missing.
 */
public final class QuizHud {
	private static final int PAD = 6;
	private static final int BACKGROUND = 0xD0101018;
	private static final int BORDER = 0xFF4F7FB0;
	private static final int TEXT = 0xFFFFFFFF;
	private static final int DIM = 0xFFA0A0A8;
	private static final int QUESTION = 0xFFFFE6A0;
	private static final int ROMANIZATION = 0xFFB8D4FF;
	private static final int WRONG = 0xFFFF6655;
	private static final int RIGHT = 0xFF66DD66;
	private static final int NOTE = 0xFFFFDD66;
	private static final float ANSWER_SCALE = 1.5f;

	private QuizHud() {
	}

	public static void extract(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		QuizController quizzes = QuizController.get();
		Quiz quiz = quizzes.quiz();
		ClientChallenge challenge = ClientChallenge.get();

		if (quiz == null || challenge.active() != null || challenge.ended() != null || MicTest.current() != null) {
			return;
		}

		if (quizzes.state() == QuizController.State.RESULT) {
			drawResult(graphics, quizzes, quiz);
		} else {
			drawQuestion(graphics, quizzes, quiz);
		}
	}

	private static void drawQuestion(GuiGraphicsExtractor graphics, QuizController quizzes, Quiz quiz) {
		Font font = Minecraft.getInstance().font;
		LangModConfig config = LangModConfig.get();
		Language language = quizzes.language();
		String question = quiz.question().text() + (quiz.question().translation() == null || !config.showEnglish ? "" : "   " + quiz.question().translation());
		String answer = quiz.answer().text();
		String romanization = language == Language.KOREAN && config.showPronunciation ? KoreanRomanizer.romanize(answer) : null;
		String translation = config.showEnglish ? quiz.answer().translation() : null;
		float answerScale = Math.max(1.0f, Math.min(ANSWER_SCALE, (graphics.guiWidth() - 4 * PAD) / (float) Math.max(1, font.width(answer))));

		String status = status(quizzes);
		String timer = (quizzes.remainingTicks() + 19) / 20 + "s";
		String attempts = "Try " + Math.min(quizzes.attempts() + 1, QuizController.MAX_ATTEMPTS) + "/" + QuizController.MAX_ATTEMPTS + "   H: hear it";
		QuizCheck check = quizzes.lastCheck();
		boolean showHeard = check != null && !check.correct() && quizzes.lastHeard() != null;
		String heard = showHeard ? "Heard: " + quizzes.lastHeard() : "";
		String missing = showHeard && !check.missing().isEmpty() ? "Missing: " + String.join(", ", check.missing()) : "";

		List<Integer> widths = new ArrayList<>(List.of(font.width(question), Math.round(font.width(answer) * answerScale),
				12 + font.width(status) + 8 + font.width(timer), font.width(attempts), font.width(heard), font.width(missing), font.width(quizzes.note()), 180));

		if (romanization != null) {
			widths.add(font.width(romanization));
		}

		if (translation != null) {
			widths.add(font.width(translation));
		}

		int width = Math.min(graphics.guiWidth() - 8, widths.stream().max(Integer::compare).orElse(180) + 2 * PAD);
		int answerHeight = Math.round(font.lineHeight * answerScale);
		int height = PAD + font.lineHeight + 4 + answerHeight + (romanization == null ? 0 : 3 + font.lineHeight)
				+ (translation == null ? 0 : 3 + font.lineHeight) + 6 + font.lineHeight + 4 + 3 + 4 + font.lineHeight
				+ (showHeard ? 4 + font.lineHeight : 0) + (missing.isEmpty() ? 0 : 3 + font.lineHeight)
				+ (quizzes.note().isEmpty() ? 0 : 3 + font.lineHeight) + PAD;
		int x = (graphics.guiWidth() - width) / 2;
		int y = 6;
		graphics.fill(x, y, x + width, y + height, BACKGROUND);
		graphics.outline(x, y, width, height, BORDER);

		int lineY = y + PAD;
		graphics.text(font, question, x + PAD, lineY, QUESTION, true);
		lineY += font.lineHeight + 4;
		ChallengeHud.drawScaled(graphics, font, answer, x + PAD, lineY, answerScale, TEXT);
		lineY += answerHeight;

		if (romanization != null) {
			lineY += 3;
			graphics.text(font, romanization, x + PAD, lineY, ROMANIZATION, true);
			lineY += font.lineHeight;
		}

		if (translation != null) {
			lineY += 3;
			graphics.text(font, translation, x + PAD, lineY, DIM, true);
			lineY += font.lineHeight;
		}

		// Microphone, status and countdown, then the time bar.
		lineY += 6;
		MicCapture mic = quizzes.mic();
		boolean listening = mic != null && !quizzes.checking() && !Pronouncer.get().busy();
		MicIndicator.drawDot(graphics, x + PAD, lineY, listening, mic != null && mic.inSpeech());
		graphics.text(font, status, x + PAD + 12, lineY, TEXT, true);
		graphics.text(font, timer, x + width - PAD - font.width(timer), lineY, DIM, true);
		int barY = lineY + font.lineHeight + 4;
		int barWidth = width - 2 * PAD;

		if (mic != null) {
			MicIndicator.drawMeter(graphics, x + PAD + 12, barY - 4, Math.min(80, barWidth - 12), mic);
		}

		float fraction = Math.max(0, Math.min(1, quizzes.remainingTicks() / (float) QuizController.ANSWER_TICKS));
		graphics.fill(x + PAD, barY + 1, x + PAD + barWidth, barY + 3, 0xFF303038);
		graphics.fill(x + PAD, barY + 1, x + PAD + Math.round(barWidth * fraction), barY + 3, ARGB.linearLerp(fraction, 0xFFE53935, 0xFF43A047));
		lineY = barY + 3 + 4;
		graphics.text(font, attempts, x + PAD, lineY, DIM, true);
		lineY += font.lineHeight;

		if (showHeard) {
			lineY += 4;
			graphics.text(font, heard, x + PAD, lineY, TEXT, true);
			lineY += font.lineHeight;
		}

		if (!missing.isEmpty()) {
			lineY += 3;
			graphics.text(font, missing, x + PAD, lineY, WRONG, true);
			lineY += font.lineHeight;
		}

		if (!quizzes.note().isEmpty()) {
			lineY += 3;
			graphics.text(font, quizzes.note(), x + PAD, lineY, NOTE, true);
		}
	}

	private static void drawResult(GuiGraphicsExtractor graphics, QuizController quizzes, Quiz quiz) {
		Font font = Minecraft.getInstance().font;
		QuizController.Outcome outcome = quizzes.outcome();
		String title = switch (outcome) {
			case CORRECT -> ChallengeHud.correct(quizzes.language());
			case WRONG -> "Good try! The answer:";
			case TIME_UP -> quizzes.note().isEmpty() ? "Time's up! The answer:" : quizzes.note();
		};
		int color = outcome == QuizController.Outcome.CORRECT ? RIGHT : outcome == QuizController.Outcome.WRONG ? WRONG : NOTE;
		String answer = quiz.answer().text();
		String translation = LangModConfig.get().showEnglish ? quiz.answer().translation() : null;

		if (outcome == QuizController.Outcome.CORRECT) {
			// A short green flash, as for an item learned.
			float fade = Math.max(0, (quizzes.resultTicks() - (QuizController.RESULT_TICKS - 15)) / 15f);
			graphics.fill(0, 0, graphics.guiWidth(), graphics.guiHeight(), ARGB.color(Math.round(fade * 60), 0x22CC44));
		}

		int width = Math.max(font.width(title), Math.max(font.width(answer), translation == null ? 0 : font.width(translation))) + 2 * PAD;
		int height = PAD + font.lineHeight + 4 + font.lineHeight + (translation == null ? 0 : 3 + font.lineHeight) + PAD;
		int x = (graphics.guiWidth() - width) / 2;
		int y = 6;
		graphics.fill(x, y, x + width, y + height, BACKGROUND);
		graphics.outline(x, y, width, height, color);
		graphics.text(font, title, x + (width - font.width(title)) / 2, y + PAD, color, true);
		graphics.text(font, answer, x + (width - font.width(answer)) / 2, y + PAD + font.lineHeight + 4, TEXT, true);

		if (translation != null) {
			graphics.text(font, translation, x + (width - font.width(translation)) / 2, y + PAD + 2 * font.lineHeight + 7, DIM, true);
		}
	}

	private static String status(QuizController quizzes) {
		if (Pronouncer.get().busy()) {
			return "Listen...";
		}

		if (quizzes.checking()) {
			return "Checking...";
		}

		MicCapture mic = quizzes.mic();
		return mic != null && mic.inSpeech() ? "Listening..." : "Say it out loud!";
	}
}
