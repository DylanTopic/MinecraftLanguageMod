package io.github.dylantopic.langmod.core.talk;

import static io.github.dylantopic.langmod.core.talk.Line.of;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import io.github.dylantopic.langmod.core.lang.Language;

/**
 * Quizzes about what the player is doing: chopping a tree asks "What are you doing?" and the
 * player answers out loud, "I am gathering wood." An answer counts when it has the key words
 * (the activity and what it is about, in any of their forms); grammar, particles and word
 * order may differ, as with villagers.
 */
public final class ActivityQuizzes {
	private static final Set<Language> LANGUAGES = EnumSet.of(Language.KOREAN, Language.ENGLISH);
	private static final Line WHAT_ARE_YOU_DOING = of("What are you doing?", "뭐 하고 있어요?");
	private static final Key WOOD_KEY = new Key("wood", List.of("wood", "tree", "trees", "log", "logs", "timber"), "나무", List.of("나무", "원목"));

	/** A key word in both languages: as shown in the answer, and the forms that count (none: not needed in that language). */
	private record Key(String english, List<String> englishForms, String korean, List<String> koreanForms) {
		Key withEnglish(String shown) {
			return new Key(shown, englishForms, korean, koreanForms);
		}
	}

	private record Answer(Line line, List<Key> keys) {
	}

	private record Spec(Line question, List<Answer> answers) {
	}

	/** Something found, met or ridden: its names in both languages and the forms that count. */
	private record Thing(String english, List<String> englishForms, String korean, List<String> koreanForms) {
		Key key(String shownEnglish) {
			return new Key(shownEnglish, englishForms, korean, koreanForms);
		}
	}

	private ActivityQuizzes() {
	}

	/** The languages quizzes are asked in. */
	public static boolean supports(Language language) {
		return LANGUAGES.contains(language);
	}

	/**
	 * The quiz for an activity.
	 *
	 * @param detail the ore, monster or vehicle for {@link Activity#ORE}, {@link Activity#FIGHTING} and
	 *     {@link Activity#RIDING} (anything else for the generic one); ignored otherwise
	 * @param variant which of the activity's answers, when it has several (any number; it wraps around)
	 */
	public static Quiz quiz(Language language, Activity activity, String detail, int variant) {
		if (!supports(language)) {
			throw new IllegalArgumentException("No quizzes in " + language.englishName());
		}

		Spec spec = spec(activity, detail == null ? "" : detail);
		Answer answer = spec.answers().get(Math.floorMod(variant, spec.answers().size()));
		boolean korean = language == Language.KOREAN;
		List<Quiz.KeyWord> keyWords = answer.keys().stream()
				.map(key -> new Quiz.KeyWord(korean ? key.korean() : key.english(), korean ? key.koreanForms() : key.englishForms()))
				.filter(key -> !key.forms().isEmpty())
				.toList();
		return new Quiz(activity, detail == null ? "" : detail, spec.question().phrase(language), answer.line().phrase(language), keyWords);
	}

	/** Whether what was said answers the quiz: every key word heard, in any of its forms. */
	public static QuizCheck check(Language language, Quiz quiz, String said) {
		List<String> missing = new ArrayList<>();

		if (language == Language.KOREAN) {
			String compact = String.join("", KoreanEars.words(said)).toLowerCase(Locale.ROOT);

			for (Quiz.KeyWord key : quiz.keyWords()) {
				if (key.forms().stream().noneMatch(form -> compact.contains(form.replace(" ", "")))) {
					missing.add(key.shown());
				}
			}
		} else {
			String padded = " " + EnglishEars.words(said).toLowerCase(Locale.ROOT) + " ";

			for (Quiz.KeyWord key : quiz.keyWords()) {
				if (key.forms().stream().noneMatch(form -> padded.contains(" " + form + " "))) {
					missing.add(key.shown());
				}
			}
		}

		return new QuizCheck(missing.isEmpty() && !VillagerTalk.isNoise(language, said), List.copyOf(missing));
	}

	private static Spec spec(Activity activity, String detail) {
		return switch (activity) {
			case WOOD -> new Spec(WHAT_ARE_YOU_DOING, List.of(
					new Answer(of("I am gathering wood.", "나무를 모으고 있어요."), List.of(WOOD_KEY, gathering("gathering", "모으고"))),
					new Answer(of("I am cutting down a tree.", "나무를 베고 있어요."), List.of(gathering("cutting", "베고"), WOOD_KEY.withEnglish("tree")))));
			case STONE -> one(WHAT_ARE_YOU_DOING, of("I am mining stone.", "돌을 캐고 있어요."),
					key("mining", List.of("mine", "mining", "mined", "dig", "digging", "break", "breaking", "get", "getting", "collect", "collecting",
							"gather", "gathering"), "캐고", List.of("캐", "깨", "모으", "모아", "부수")),
					key("stone", List.of("stone", "stones", "rock", "rocks", "cobblestone"), "돌", List.of("돌", "바위")));
			case ORE -> {
				Thing ore = ore(detail);
				yield one(of("What did you find?", "뭘 찾았어요?"),
						of("I found " + ore.english() + "!", ore.korean() + Korean.object(ore.korean()) + " 찾았어요!"),
						key("found", List.of("found", "find", "got", "have", "discovered"), "찾았어요", List.of("찾았", "찾아", "찾음", "발견")),
						ore.key(ore.englishForms().getFirst()));
			}
			case DIGGING -> one(WHAT_ARE_YOU_DOING, of("I am digging.", "땅을 파고 있어요."),
					key("digging", List.of("dig", "digging", "dug"), "파고", List.of("파")),
					key("", List.of(), "땅", List.of("땅", "흙", "구멍", "모래")));
			case FARMING -> one(WHAT_ARE_YOU_DOING, of("I am farming.", "농사를 짓고 있어요."),
					key("farming", List.of("farm", "farming", "plant", "planting", "harvest", "harvesting", "grow", "growing"), "농사",
							List.of("농사", "수확", "심", "키우", "키워", "농장")));
			case FIGHTING -> {
				Thing monster = monster(detail);
				yield one(of("What is happening?", "무슨 일이에요?"),
						of("I am fighting " + monster.english() + "!", monster.korean() + Korean.with(monster.korean()) + " 싸우고 있어요!"),
						key("fighting", List.of("fight", "fighting", "fought", "attack", "attacking", "kill", "killing", "hit", "hitting", "battle",
								"battling"), "싸우고", List.of("싸우", "싸워", "싸움", "싸웠", "공격", "때리", "때려", "잡")),
						monster.key(monster.englishForms().getFirst()));
			}
			case HUNTING -> one(WHAT_ARE_YOU_DOING, of("I am hunting.", "사냥하고 있어요."),
					key("hunting", List.of("hunt", "hunting", "hunted"), "사냥", List.of("사냥")));
			case FISHING -> one(WHAT_ARE_YOU_DOING, of("I am fishing.", "낚시하고 있어요."),
					key("fishing", List.of("fish", "fishing"), "낚시", List.of("낚시")));
			case EATING -> one(WHAT_ARE_YOU_DOING, of("I am eating.", "밥을 먹고 있어요."),
					key("eating", List.of("eat", "eating", "ate"), "먹고", List.of("먹")));
			case HUNGRY -> one(of("Are you okay?", "괜찮아요?"), of("I am hungry.", "배고파요."),
					key("hungry", List.of("hungry", "starving"), "배고파요", List.of("배고", "배가고")));
			case SWIMMING -> one(WHAT_ARE_YOU_DOING, of("I am swimming.", "수영하고 있어요."),
					key("swimming", List.of("swim", "swimming", "swam"), "수영", List.of("수영", "헤엄")));
			case RIDING -> riding(detail);
			case BUILDING -> one(WHAT_ARE_YOU_DOING, of("I am building a house.", "집을 짓고 있어요."),
					key("building", List.of("build", "building", "built", "make", "making"), "짓고", List.of("짓", "지어", "지었", "만들")),
					key("house", List.of("house", "home"), "집", List.of("집")));
			case WAKING_UP -> one(of("Did you sleep well?", "잘 잤어요?"), of("Yes, I slept well.", "네, 잘 잤어요."),
					key("slept", List.of("slept", "sleep"), "잤어요", List.of("잤")),
					key("well", List.of("well", "good", "great", "fine"), "", List.of()));
			case NETHER -> one(of("Where are you?", "어디에 있어요?"), of("I am in the Nether. It is hot!", "네더에 있어요. 정말 더워요!"),
					key("Nether", List.of("nether"), "네더", List.of("네더")),
					key("hot", List.of("hot", "warm"), "더워요", List.of("더워", "덥", "더운")));
			case RAIN -> one(of("How is the weather?", "날씨가 어때요?"), of("It is raining.", "비가 와요."),
					key("raining", List.of("rain", "raining", "rainy", "rains"), "비가", List.of("비가", "비와", "비오", "비내")));
		};
	}

	/** Gathering, collecting or cutting down: any of them counts for wood. */
	private static Key gathering(String english, String korean) {
		return key(english, List.of("gather", "gathering", "gathered", "collect", "collecting", "get", "getting", "chop", "chopping", "cut", "cutting"),
				korean, List.of("모으", "모아", "모았", "모을", "모음", "베", "자르", "잘라", "캐"));
	}

	private static Spec riding(String detail) {
		Key riding = key("riding", List.of("ride", "riding", "rode", "on", "in"), "타고", List.of("타"));
		return switch (detail) {
			case "boat" -> one(WHAT_ARE_YOU_DOING, of("I am in a boat.", "보트를 타고 있어요."),
					key("boat", List.of("boat", "boats"), "보트", List.of("보트", "배")), riding.withEnglish("in"));
			case "minecart" -> one(WHAT_ARE_YOU_DOING, of("I am riding a minecart.", "광산 수레를 타고 있어요."),
					riding, key("minecart", List.of("minecart", "mine cart", "cart"), "광산 수레", List.of("수레", "카트")));
			default -> one(WHAT_ARE_YOU_DOING, of("I am riding a horse.", "말을 타고 있어요."),
					riding, key("horse", List.of("horse", "horses", "pony"), "말", List.of("말")));
		};
	}

	private static Thing ore(String detail) {
		return switch (detail) {
			case "coal" -> new Thing("coal", List.of("coal"), "석탄", List.of("석탄"));
			case "copper" -> new Thing("copper", List.of("copper"), "구리", List.of("구리"));
			case "gold" -> new Thing("gold", List.of("gold", "golden"), "금", List.of("금을", "금이", "금찾", "황금", "금광"));
			case "redstone" -> new Thing("redstone", List.of("redstone", "red stone"), "레드스톤", List.of("레드스톤"));
			case "lapis" -> new Thing("lapis lazuli", List.of("lapis", "lazuli"), "청금석", List.of("청금석"));
			case "diamond" -> new Thing("a diamond", List.of("diamond", "diamonds"), "다이아몬드", List.of("다이아몬드", "다이아"));
			case "emerald" -> new Thing("an emerald", List.of("emerald", "emeralds"), "에메랄드", List.of("에메랄드", "에메랄"));
			default -> new Thing("iron", List.of("iron"), "철", List.of("철"));
		};
	}

	private static Thing monster(String detail) {
		return switch (detail) {
			case "zombie" -> new Thing("a zombie", List.of("zombie", "zombies"), "좀비", List.of("좀비"));
			case "skeleton" -> new Thing("a skeleton", List.of("skeleton", "skeletons"), "스켈레톤", List.of("스켈레톤", "해골"));
			case "spider" -> new Thing("a spider", List.of("spider", "spiders"), "거미", List.of("거미"));
			case "creeper" -> new Thing("a creeper", List.of("creeper", "creepers"), "크리퍼", List.of("크리퍼"));
			case "enderman" -> new Thing("an enderman", List.of("enderman", "endermen", "ender man"), "엔더맨", List.of("엔더맨", "엔더 맨"));
			case "slime" -> new Thing("a slime", List.of("slime", "slimes"), "슬라임", List.of("슬라임"));
			case "witch" -> new Thing("a witch", List.of("witch", "witches"), "마녀", List.of("마녀"));
			default -> new Thing("a monster", List.of("monster", "monsters", "mob", "mobs"), "몬스터", List.of("몬스터", "괴물"));
		};
	}

	private static Spec one(Line question, Line answer, Key... keys) {
		return new Spec(question, List.of(new Answer(answer, List.of(keys))));
	}

	private static Key key(String english, List<String> englishForms, String korean, List<String> koreanForms) {
		return new Key(english, englishForms, korean, koreanForms);
	}
}
