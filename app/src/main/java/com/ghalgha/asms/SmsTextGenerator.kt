package com.ghalgha.asms

import kotlin.random.Random

/**
 * Offline Russian sentence generator. Each subject/verb/object triple is curated
 * so grammatical gender, number and case agree without an online service.
 */
object SmsTextGenerator {
    private data class Sentence(val subject: String, val verb: String, val objectText: String)

    private val sentences = listOf(
        Sentence("Старый маяк", "осветил", "далёкий берег"),
        Sentence("Маленькая сова", "заметила", "яркую звезду"),
        Sentence("Зелёный поезд", "пересёк", "пустынную долину"),
        Sentence("Тихий ветер", "качнул", "высокие сосны"),
        Sentence("Утренняя заря", "окрасила", "розовые облака"),
        Sentence("Добрый садовник", "полил", "молодые цветы"),
        Sentence("Серый кот", "нашёл", "тёплое место"),
        Sentence("Белая чайка", "облетела", "морскую бухту"),
        Sentence("Летний дождь", "освежил", "пыльные улицы"),
        Sentence("Смелая девочка", "открыла", "старую шкатулку"),
        Sentence("Ночной сторож", "услышал", "странный шорох"),
        Sentence("Яркое солнце", "согрело", "каменную стену"),
        Sentence("Быстрая река", "пересекла", "зелёный луг"),
        Sentence("Молодой художник", "нарисовал", "горный пейзаж"),
        Sentence("Синяя птица", "покинула", "тихий двор"),
        Sentence("Осенний ветер", "поднял", "жёлтые листья"),
        Sentence("Маленький корабль", "прошёл", "узкий пролив"),
        Sentence("Старая мельница", "перемолола", "запас зерна"),
        Sentence("Ранний поезд", "покинул", "пустой перрон"),
        Sentence("Весёлая музыка", "напомнила", "летний вечер"),
        Sentence("Лесная тропа", "привела", "к синему озеру"),
        Sentence("Тёплый рассвет", "разбудил", "спящий город"),
        Sentence("Опытный мастер", "починил", "старые часы"),
        Sentence("Красная лодка", "пересекла", "спокойную реку"),
        Sentence("Морской ветер", "принёс", "свежий воздух"),
        Sentence("Маленький фонарь", "осветил", "узкую дорожку"),
        Sentence("Снежная буря", "укрыла", "дальние холмы"),
        Sentence("Верный пёс", "нашёл", "потерянный мяч"),
        Sentence("Золотая осень", "украсила", "городской парк"),
        Sentence("Тихая мелодия", "напомнила", "детские годы"),
        Sentence("Солнечный луч", "коснулся", "старого окна"),
        Sentence("Большая волна", "накрыла", "песчаный берег"),
        Sentence("Умная ворона", "спрятала", "блестящую монету"),
        Sentence("Сельский почтальон", "принёс", "важное письмо"),
        Sentence("Свежий ветер", "разогнал", "серые тучи"),
        Sentence("Светлая комната", "сохранила", "приятное тепло"),
        Sentence("Рыжая лиса", "перешла", "лесную поляну"),
        Sentence("Старый дуб", "укрыл", "маленькую скамейку"),
        Sentence("Раннее утро", "подарило", "ясный день"),
        Sentence("Молодая берёза", "украсила", "тихий двор")
    )

    private val adverbs = listOf(
        "тихо", "бережно", "внезапно", "спокойно", "ловко",
        "осторожно", "быстро", "радостно", "медленно", "внимательно"
    )

    fun generate(): String {
        repeat(20) {
            val item = sentences.random()
            val adverb = if (Random.nextBoolean()) " ${adverbs.random()}" else ""
            val result = "${item.subject}$adverb ${item.verb} ${item.objectText}."
            if (result.codePointCount(0, result.length) in 3..68) return result
        }
        return "Хорошего дня!"
    }
}
