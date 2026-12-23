package com.example.kbell.core.model

import com.example.kbell.core.pose.Posture

/**
 * Exercises that ship with the app. Ids are fixed because [Exercise.nextStepExerciseId]
 * refers to them and saved workouts keep the id of the exercise.
 *
 * The first ten keep the numbers 1–10 they always had. A built-in exercise added later takes a
 * negative number: the database hands a user's own exercise the next free positive number, so a
 * new built-in one can never land on a record the user made. 0 keeps its meaning everywhere,
 * "not stored yet".
 */
object BuiltInExercises {
    const val SWING_TWO_HANDS = 1L
    const val SWING_ONE_HAND = 2L
    const val GOBLET_SQUAT = 3L
    const val LUNGE = 4L
    const val CLEAN = 5L
    const val PRESS = 6L
    const val SNATCH = 7L
    const val ROW = 8L
    const val GET_UP = 9L
    const val CARRY = 10L

    /** The last positive id; the exercises added after it are numbered below zero. */
    const val LAST_POSITIVE_ID = CARRY

    /*
     * Added with the second release. Exercises without repetitions are counted by time: they
     * have no rule and no motion template, so they are never recognised by movement and are
     * chosen by hand. None of them leads on to another by itself.
     */
    const val RACKED_HOLD_TWO_HANDS = -1L
    const val RACKED_HOLD_ONE_HAND = -2L
    const val SUITCASE_HOLD = -3L
    const val MARCH_IN_PLACE = -4L
    const val FOREARM_PLANK = -5L
    const val SIDE_PLANK = -6L
    const val DEADLIFT = -7L
    const val ROMANIAN_DEADLIFT = -8L
    const val BICEPS_CURL = -9L
    const val FLOOR_PRESS = -10L
    const val AIR_SQUAT = -11L
    const val WALL_SIT = -12L

    /*
     * Synonyms are the other names people type into the search of the pick screen.
     *
     * Thresholds are in torso lengths above the hips (heights) or degrees (angles). They sit
     * roughly a third of the way from each end of the expected range, so a repetition is counted
     * as soon as the movement clearly covers both ends. Tune them with the debug overlay.
     *
     * Motion templates describe the same ranges for recognising an exercise from its first
     * repetitions. Their numbers are estimates of a real body and need the same tuning.
     */
    val all: List<Exercise> = listOf(
        Exercise(
            id = SWING_TWO_HANDS,
            name = "Махи двумя руками",
            synonyms = listOf("свинг", "классические махи", "махи гири", "swing"),
            description = "Гиря двумя руками: замах между ног, мах до уровня груди, руки прямые.",
            mode = CountingMode.REPS,
            sides = Sides.BILATERAL,
            primaryMuscles = listOf(Muscle.POSTERIOR, Muscle.CORE),
            secondaryMuscles = listOf(Muscle.BACK, Muscle.SHOULDERS),
            rule = RepRule(SignalId.WRIST_HEIGHT, enter = -0.3, exit = 0.2),
            workSeconds = 40,
            restSeconds = 20,
            nextStepExerciseId = SWING_ONE_HAND,
            builtIn = true,
            template = MotionTemplate(
                signal = SignalId.WRIST_HEIGHT,
                low = -0.5,
                high = 0.7,
                arms = Arms.BOTH,
                elbowMin = 165.0,
                elbowMax = 175.0,
            ),
        ),
        Exercise(
            id = SWING_ONE_HAND,
            name = "Махи одной рукой",
            synonyms = listOf("свинг одной рукой", "одноручные махи", "one arm swing"),
            description = "Гиря в одной руке: замах между ног, мах до уровня груди.",
            mode = CountingMode.REPS,
            sides = Sides.UNILATERAL,
            primaryMuscles = listOf(Muscle.POSTERIOR, Muscle.CORE),
            secondaryMuscles = listOf(Muscle.BACK, Muscle.SHOULDERS),
            rule = RepRule(SignalId.WRIST_HEIGHT, enter = -0.3, exit = 0.2),
            workSeconds = 40,
            restSeconds = 20,
            nextStepExerciseId = null,
            builtIn = true,
            template = MotionTemplate(
                signal = SignalId.WRIST_HEIGHT,
                low = -0.5,
                high = 0.7,
                arms = Arms.ONE,
                elbowMin = 165.0,
                elbowMax = 175.0,
            ),
        ),
        Exercise(
            id = GOBLET_SQUAT,
            name = "Гоблет-присед",
            synonyms = listOf("гоблет", "присед с гирей", "приседания с гирей", "goblet squat"),
            description = "Гиря у груди, присед до параллели бёдер, спина прямая.",
            mode = CountingMode.REPS,
            sides = Sides.BILATERAL,
            primaryMuscles = listOf(Muscle.QUADS, Muscle.POSTERIOR),
            secondaryMuscles = listOf(Muscle.CORE),
            rule = RepRule(SignalId.KNEE_ANGLE, enter = 115.0, exit = 145.0, bellAtChest = true),
            workSeconds = 40,
            restSeconds = 20,
            nextStepExerciseId = LUNGE,
            builtIn = true,
            template = MotionTemplate(
                signal = SignalId.KNEE_ANGLE,
                low = 90.0,
                high = 172.0,
                ankleSpread = 0.8,
            ),
        ),
        Exercise(
            id = LUNGE,
            name = "Выпады с гирей",
            synonyms = listOf("выпады", "выпад", "lunge"),
            description = "Гиря у груди, шаг назад, колено почти до пола.",
            mode = CountingMode.REPS,
            sides = Sides.BILATERAL,
            primaryMuscles = listOf(Muscle.QUADS, Muscle.POSTERIOR),
            secondaryMuscles = listOf(Muscle.CORE),
            rule = RepRule(SignalId.HIP_HEIGHT, enter = 1.4, exit = 1.7, bellAtChest = true),
            workSeconds = 40,
            restSeconds = 20,
            nextStepExerciseId = null,
            builtIn = true,
            template = MotionTemplate(
                signal = SignalId.HIP_HEIGHT,
                low = 1.15,
                high = 1.85,
                ankleSpread = 2.0,
            ),
        ),
        Exercise(
            id = CLEAN,
            name = "Взятие на грудь",
            synonyms = listOf("клин", "взятие", "clean"),
            description = "Гиря одним движением из замаха в упор у плеча, локоть прижат.",
            mode = CountingMode.REPS,
            sides = Sides.UNILATERAL,
            primaryMuscles = listOf(Muscle.POSTERIOR, Muscle.BACK),
            secondaryMuscles = listOf(Muscle.SHOULDERS, Muscle.ARMS, Muscle.CORE),
            rule = RepRule(SignalId.WRIST_HEIGHT, enter = -0.2, exit = 0.35),
            workSeconds = 40,
            restSeconds = 20,
            nextStepExerciseId = SNATCH,
            builtIn = true,
            template = MotionTemplate(
                signal = SignalId.WRIST_HEIGHT,
                low = -0.45,
                high = 0.85,
                arms = Arms.ONE,
                elbowMin = 45.0,
                elbowMax = 172.0,
            ),
        ),
        Exercise(
            id = PRESS,
            name = "Жим над головой",
            synonyms = listOf("жим стоя", "толчок", "швунг", "press", "push press"),
            description = "Жим, швунг или толчок из упора у плеча в положение над головой.",
            mode = CountingMode.REPS,
            sides = Sides.UNILATERAL,
            primaryMuscles = listOf(Muscle.SHOULDERS),
            secondaryMuscles = listOf(Muscle.ARMS, Muscle.CORE),
            rule = RepRule(SignalId.WRIST_HEIGHT, enter = 1.6, exit = 1.2),
            workSeconds = 40,
            restSeconds = 20,
            nextStepExerciseId = null,
            builtIn = true,
            template = MotionTemplate(
                signal = SignalId.WRIST_HEIGHT,
                low = 0.85,
                high = 2.15,
                arms = Arms.ONE,
                elbowMin = 45.0,
                elbowMax = 172.0,
            ),
        ),
        Exercise(
            id = SNATCH,
            name = "Рывок",
            synonyms = listOf("снэтч", "snatch"),
            description = "Гиря одним движением из замаха над головой, рука прямая.",
            mode = CountingMode.REPS,
            sides = Sides.UNILATERAL,
            primaryMuscles = listOf(Muscle.POSTERIOR, Muscle.SHOULDERS),
            secondaryMuscles = listOf(Muscle.BACK, Muscle.CORE, Muscle.ARMS),
            rule = RepRule(SignalId.WRIST_HEIGHT, enter = 0.2, exit = 1.1),
            workSeconds = 40,
            restSeconds = 20,
            nextStepExerciseId = null,
            builtIn = true,
            template = MotionTemplate(
                signal = SignalId.WRIST_HEIGHT,
                low = -0.5,
                high = 2.15,
                arms = Arms.ONE,
                elbowMin = 160.0,
                elbowMax = 176.0,
            ),
        ),
        Exercise(
            id = ROW,
            name = "Тяга в наклоне",
            synonyms = listOf("тяга к поясу", "тяга гири к поясу", "row"),
            description = "Корпус наклонён, гиря одной рукой к поясу.",
            mode = CountingMode.REPS,
            sides = Sides.UNILATERAL,
            primaryMuscles = listOf(Muscle.BACK),
            secondaryMuscles = listOf(Muscle.ARMS, Muscle.POSTERIOR),
            rule = RepRule(SignalId.ELBOW_ANGLE, enter = 110.0, exit = 145.0),
            workSeconds = 40,
            restSeconds = 20,
            nextStepExerciseId = null,
            builtIn = true,
            template = MotionTemplate(
                signal = SignalId.ELBOW_ANGLE,
                low = 50.0,
                high = 168.0,
                arms = Arms.ONE,
                posture = Posture.BENT_OVER,
            ),
        ),
        Exercise(
            id = GET_UP,
            name = "Турецкий подъём",
            synonyms = listOf("турецкий", "get up", "getup", "tgu"),
            description = "Подъём с земли с гирей над головой и обратный уход. Считается по времени.",
            mode = CountingMode.TIME,
            sides = Sides.UNILATERAL,
            primaryMuscles = listOf(Muscle.CORE, Muscle.SHOULDERS),
            secondaryMuscles = listOf(Muscle.BACK, Muscle.QUADS, Muscle.POSTERIOR),
            rule = null,
            workSeconds = 60,
            restSeconds = 30,
            nextStepExerciseId = null,
            builtIn = true,
            template = MotionTemplate(posture = Posture.LOW),
        ),
        Exercise(
            id = CARRY,
            name = "Переноска",
            synonyms = listOf("прогулка фермера", "фермерская прогулка", "переноска гири", "carry"),
            description = "Гиря в опущенной руке, ходьба с прямой спиной. Считается по времени.",
            mode = CountingMode.TIME,
            sides = Sides.UNILATERAL,
            primaryMuscles = listOf(Muscle.CORE, Muscle.QUADS),
            secondaryMuscles = listOf(Muscle.BACK, Muscle.SHOULDERS, Muscle.ARMS),
            rule = null,
            workSeconds = 40,
            restSeconds = 20,
            nextStepExerciseId = null,
            builtIn = true,
        ),
        Exercise(
            id = RACKED_HOLD_TWO_HANDS,
            name = "Удержание гири у груди двумя руками",
            synonyms = listOf("удержание у груди", "фронтальное удержание", "racked hold"),
            description = "Гиря у груди двумя руками, локти прижаты. Стойте неподвижно до конца круга.",
            mode = CountingMode.TIME,
            sides = Sides.BILATERAL,
            primaryMuscles = listOf(Muscle.CORE),
            secondaryMuscles = listOf(Muscle.QUADS, Muscle.BACK, Muscle.SHOULDERS),
            rule = null,
            workSeconds = 40,
            restSeconds = 20,
            nextStepExerciseId = null,
            builtIn = true,
        ),
        Exercise(
            id = RACKED_HOLD_ONE_HAND,
            name = "Удержание гири у плеча одной рукой",
            synonyms = listOf("удержание у плеча", "racked hold one arm"),
            description = "Гиря у плеча одной рукой, локоть прижат, корпус не заваливается. " +
                "По кругу на каждую руку, стороны чередуются.",
            mode = CountingMode.TIME,
            sides = Sides.UNILATERAL,
            primaryMuscles = listOf(Muscle.CORE),
            secondaryMuscles = listOf(Muscle.SHOULDERS, Muscle.ARMS, Muscle.BACK),
            rule = null,
            workSeconds = 30,
            restSeconds = 20,
            nextStepExerciseId = null,
            builtIn = true,
        ),
        Exercise(
            id = SUITCASE_HOLD,
            name = "Статическое удержание гири сбоку",
            synonyms = listOf("удержание сбоку", "чемодан", "suitcase hold"),
            description = "Гиря в опущенной руке сбоку. Стойте на месте с прямой спиной, не наклоняясь в сторону. " +
                "По кругу на каждую руку.",
            mode = CountingMode.TIME,
            sides = Sides.UNILATERAL,
            primaryMuscles = listOf(Muscle.CORE),
            secondaryMuscles = listOf(Muscle.ARMS, Muscle.SHOULDERS, Muscle.BACK),
            rule = null,
            workSeconds = 30,
            restSeconds = 20,
            nextStepExerciseId = null,
            builtIn = true,
        ),
        Exercise(
            id = MARCH_IN_PLACE,
            name = "Марш на месте с гирей у груди",
            synonyms = listOf("марш", "шаги на месте", "march"),
            description = "Гиря у груди двумя руками. Поочерёдно поднимайте колени, не сходя с места. Считается по времени: " +
                "шаги повторениями не считаются.",
            mode = CountingMode.TIME,
            sides = Sides.BILATERAL,
            primaryMuscles = listOf(Muscle.CORE),
            secondaryMuscles = listOf(Muscle.QUADS, Muscle.POSTERIOR),
            rule = null,
            workSeconds = 40,
            restSeconds = 20,
            nextStepExerciseId = null,
            builtIn = true,
        ),
        Exercise(
            id = FOREARM_PLANK,
            name = "Планка на предплечьях",
            synonyms = listOf("plank", "forearm plank"),
            description = "Упор на предплечья и носки, тело — прямая линия, без гири. Считается по времени.",
            mode = CountingMode.TIME,
            sides = Sides.BILATERAL,
            primaryMuscles = listOf(Muscle.CORE),
            secondaryMuscles = listOf(Muscle.SHOULDERS),
            rule = null,
            workSeconds = 30,
            restSeconds = 30,
            nextStepExerciseId = null,
            builtIn = true,
            noEquipment = true,
        ),
        Exercise(
            id = SIDE_PLANK,
            name = "Боковая планка",
            synonyms = listOf("планка сбоку", "side plank"),
            description = "Упор на предплечье и бок стопы, тело — прямая линия, без гири. " +
                "По кругу на каждую сторону; сторона здесь — та, на которой лежит опора.",
            mode = CountingMode.TIME,
            sides = Sides.UNILATERAL,
            primaryMuscles = listOf(Muscle.CORE),
            secondaryMuscles = listOf(Muscle.SHOULDERS, Muscle.POSTERIOR),
            rule = null,
            workSeconds = 30,
            restSeconds = 20,
            nextStepExerciseId = null,
            builtIn = true,
            noEquipment = true,
            sideRole = SideRole.SUPPORT,
        ),
        Exercise(
            id = DEADLIFT,
            name = "Становая тяга с гирей",
            synonyms = listOf("становая тяга гири", "классическая становая", "kettlebell deadlift"),
            description = "Гиря между стопами. Возьмите дужку двумя руками, выпрямитесь и верните гирю на пол. " +
                "За интервал выполните несколько подъёмов.",
            mode = CountingMode.TIME,
            sides = Sides.BILATERAL,
            primaryMuscles = listOf(Muscle.POSTERIOR, Muscle.QUADS),
            secondaryMuscles = listOf(Muscle.BACK, Muscle.CORE),
            rule = null,
            workSeconds = 30,
            restSeconds = 30,
            nextStepExerciseId = null,
            builtIn = true,
        ),
        Exercise(
            id = ROMANIAN_DEADLIFT,
            name = "Румынская тяга с гирей",
            synonyms = listOf("румынка", "румынская тяга гири", "romanian deadlift", "rdl"),
            description = "Начните стоя с гирей в обеих руках. Слегка согните колени, отведите таз назад " +
                "и опустите гирю вдоль ног. Выпрямитесь. Касаться пола не нужно.",
            mode = CountingMode.TIME,
            sides = Sides.BILATERAL,
            primaryMuscles = listOf(Muscle.POSTERIOR),
            secondaryMuscles = listOf(Muscle.BACK, Muscle.CORE),
            rule = null,
            workSeconds = 30,
            restSeconds = 30,
            nextStepExerciseId = null,
            builtIn = true,
        ),
        Exercise(
            id = BICEPS_CURL,
            name = "Сгибание рук с гирей",
            synonyms = listOf("подъём гири на бицепс", "сгибания двумя руками", "biceps curl"),
            description = "Держите гирю двумя руками, локти у корпуса. Согните руки и опустите гирю. " +
                "Повтор засчитывается при разгибании рук. Оба локтя должны быть в кадре.",
            mode = CountingMode.REPS,
            sides = Sides.BILATERAL,
            primaryMuscles = listOf(Muscle.ARMS),
            secondaryMuscles = listOf(Muscle.SHOULDERS),
            rule = RepRule(SignalId.ELBOW_ANGLE, enter = 110.0, exit = 145.0),
            workSeconds = 30,
            restSeconds = 30,
            nextStepExerciseId = null,
            builtIn = true,
        ),
        Exercise(
            id = FLOOR_PRESS,
            name = "Жим гири лёжа на полу",
            synonyms = listOf("жим лёжа одной рукой", "жим с пола", "floor press"),
            description = "Лёжа на спине, выжмите гирю одной рукой вверх от груди и плавно опустите " +
                "локоть до пола. Меняйте руку каждый круг. Для равного времени выберите чётное число кругов.",
            mode = CountingMode.TIME,
            sides = Sides.UNILATERAL,
            primaryMuscles = listOf(Muscle.CHEST),
            secondaryMuscles = listOf(Muscle.ARMS, Muscle.SHOULDERS),
            rule = null,
            workSeconds = 30,
            restSeconds = 20,
            nextStepExerciseId = null,
            builtIn = true,
        ),
        Exercise(
            id = AIR_SQUAT,
            name = "Воздушные приседания",
            synonyms = listOf("приседания без гири", "воздушный присед", "приседания с собственным весом", "air squat", "bodyweight squat"),
            description = "Приседайте с собственным весом. Держите колени и стопы в кадре. " +
                "Камера засчитывает повтор, когда вы встаёте из приседа.",
            mode = CountingMode.REPS,
            sides = Sides.BILATERAL,
            primaryMuscles = listOf(Muscle.QUADS, Muscle.POSTERIOR),
            secondaryMuscles = listOf(Muscle.CORE),
            rule = RepRule(SignalId.KNEE_ANGLE, enter = 115.0, exit = 145.0),
            workSeconds = 40,
            restSeconds = 20,
            nextStepExerciseId = null,
            builtIn = true,
            noEquipment = true,
        ),
        Exercise(
            id = WALL_SIT,
            name = "Стульчик у стены",
            synonyms = listOf("статический присед", "стульчик у стенки", "wall sit"),
            description = "Прижмитесь спиной к стене и опуститесь в положение сидя. " +
                "Удерживайте его до конца интервала.",
            mode = CountingMode.TIME,
            sides = Sides.BILATERAL,
            primaryMuscles = listOf(Muscle.QUADS),
            secondaryMuscles = listOf(Muscle.POSTERIOR),
            rule = null,
            workSeconds = 30,
            restSeconds = 30,
            nextStepExerciseId = null,
            builtIn = true,
            noEquipment = true,
        ),
    )

    fun byId(id: Long): Exercise? = all.firstOrNull { it.id == id }

    private val place: Map<Long, Int> = all.withIndex().associate { it.value.id to it.index }

    /**
     * The order of the library on the pick screen: the built-in exercises as in [all], then the
     * user's own by their numbers. A built-in exercise stored with a number it no longer has
     * comes last among them.
     */
    val catalogOrder: Comparator<Exercise> =
        compareBy<Exercise> { !it.builtIn }
            .thenBy { place[it.id] ?: Int.MAX_VALUE }
            .thenBy { it.id }
}
