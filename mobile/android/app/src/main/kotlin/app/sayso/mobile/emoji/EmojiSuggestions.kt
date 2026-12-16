package app.sayso.mobile.emoji

import app.sayso.mobile.engine.Suggestion
import app.sayso.mobile.engine.isWordChar

/** Built with the font-filtered catalog, never searched by prefix. */
internal class EmojiSuggestions(catalog: EmojiCatalog) {
    private val words = buildMap {
        for (line in ALIASES.lineSequence()) {
            val emoji = catalog.find(line.substringBefore(' ')) ?: continue
            for (word in line.substringAfter(' ').split(' ')) put(word, emoji)
        }
    }

    fun match(before: String, candidates: List<Suggestion>, tones: EmojiTones): String? {
        val afterSpace = before.endsWith(' ')
        val end = if (afterSpace) before.length - 1 else before.length
        var start = end
        while (start > 0 && isWordChar(before[start - 1])) start--
        if (start == end) return null
        val word = before.substring(start, end).lowercase()
        words[word]?.let { return tones.preferred(it) }
        // Never turn completions, next-word guesses or short function words into emoji.
        if (afterSpace || word.length < 4) return null
        val correction = candidates.firstOrNull { it.isAutoCommit }?.text?.lowercase() ?: return null
        if (correction.length != word.length) return null
        val emoji = words[correction] ?: return null
        val i = word.indices.firstOrNull { word[it] != correction[it] } ?: return null
        if (i + 1 == word.length || word[i] != correction[i + 1] || word[i + 1] != correction[i] ||
            !word.regionMatches(i + 2, correction, i + 2, word.length - i - 2)) return null
        return tones.preferred(emoji)
    }

    private companion object {
        // List plurals explicitly: blindly stripping s would turn his into reactions.
        val ALIASES = """
            🔥 fire fires lit
            ❤️ heart hearts love
            💔 heartbreak heartbroken
            💕 affection
            😍 adore gorgeous
            🥰 cute aww
            😘 kiss kisses
            🤗 hug hugs
            😂 laugh laughing lol lmao haha
            🤣 rofl lmfao
            😊 happy smile
            😁 grin
            😉 wink
            😜 silly goofy
            🥺 please pls
            😢 sad sadness
            😭 cry crying
            😡 angry mad
            😤 frustrated annoyed
            😎 cool sunglasses
            😅 sweat awkward
            🙄 eyeroll
            😬 cringe yikes
            😱 scream scared
            😮 wow omg
            🤯 mind mindblown
            🤔 thinking hmm sus
            🤨 skeptical
            🤷 shrug idk
            🤦 facepalm smh
            🤬 wtf damn
            🤫 quiet shh
            🤞 luck lucky
            😴 sleep sleepy tired goodnight
            💤 zzz snooze
            🤒 sick fever
            🤧 sneeze sneezing
            🤢 nauseous gross
            🤮 vomit puke
            🥶 cold freezing
            🥵 hot sweating
            😇 angel blessed
            😈 devil evil
            💩 poop crap
            💀 skull dead rip
            👻 ghost ghosts
            👽 alien aliens
            🤖 robot robots
            🤡 clown
            👀 eyes
            🧠 brain brains
            👂 ear ears
            👍 yes yep thumbs bet
            👎 no nope
            👌 ok okay
            🙏 thanks thx pray sorry
            👏 clap clapping
            💪 flex strong
            ✌️ peace victory
            👋 wave waving hi hey bye brb
            🤝 handshake deal
            🙌 yay hooray
            ☝️ up
            👇 down
            💯 100 hundred
            ✅ check done
            ❌ wrong
            ⚠️ warning caution
            🛑 stop
            🚦 go traffic
            💥 boom explosion
            🚀 rocket rockets
            ⭐ star stars
            ✨ sparkle sparkles
            🌟 glow glowing
            ☀️ sun sunny
            🌅 morning sunrise
            🌙 moon night
            🌧️ rain raining
            ❄️ snow snowy
            ⛄ snowman
            ⚡ lightning thunder fast
            🌈 rainbow rainbows
            ☁️ cloud clouds
            🌊 ocean sea
            🌍 earth world
            🌹 rose roses
            🌸 flower flowers
            🌻 sunflower
            🌳 tree trees
            🌱 plant plants
            🍂 autumn
            🐶 dog dogs
            🐱 cat cats
            🐐 goat goats
            🐻 bear bears
            🐰 bunny rabbit
            🦊 fox
            🦁 lion
            🐯 tiger
            🐵 monkey
            🦄 unicorn
            🐴 horse
            🐷 pig
            🐮 cow
            🐔 chicken
            🐧 penguin
            🐦 bird birds
            🐝 bee bees
            🦋 butterfly butterflies
            🐍 snake
            🐢 turtle
            🐟 fish
            🐳 whale
            🦈 shark
            🍕 pizza pizzas
            🌮 taco tacos
            🌯 burrito burritos
            🍔 burger burgers
            🍟 fries
            🍣 sushi
            🍜 ramen noodles
            🍝 spaghetti pasta
            🍿 popcorn
            🥗 salad
            🍞 bread toast
            🥓 bacon
            🥚 egg eggs
            🧀 cheese
            🍎 apple apples
            🍌 banana bananas
            🍓 strawberry strawberries
            🍉 watermelon
            🥑 avocado
            🌶️ spicy chili
            🍪 cookie cookies
            🍫 chocolate
            🍩 donut donuts
            🍦 icecream
            🍽️ food lunch hungry
            😋 yum yummy
            ☕ coffee tea
            💧 water thirsty
            🍺 beer beers
            🍷 wine
            🍻 cheers drinks
            🍸 cocktail cocktails
            🎂 cake birthday
            🥳 party celebrate
            🎉 congrats congratulations
            🎈 balloon balloons
            🎁 gift gifts
            🎄 christmas xmas
            🎃 halloween pumpkin
            💍 ring engaged
            👑 crown king
            🏆 trophy win
            ⚽ soccer
            🏈 football
            🏀 basketball
            ⚾ baseball
            🎾 tennis
            🏃 run running
            🚶 walk walking
            🚲 bike bicycle
            🎮 game games
            🎲 dice
            🎵 music song
            🎤 mic sing
            🎸 guitar
            🎧 headphones
            🎬 movie movies
            📸 photo photos
            🎨 art paint
            🚗 car cars
            ✈️ plane airplane
            🚂 train
            🚌 bus
            🚢 ship boat
            🏠 home house
            🏖️ beach vacation
            💼 work
            💰 money cash
            💵 dollar dollars
            💎 diamond diamonds
            📱 phone mobile
            📞 call calling
            📧 email mail
            💻 laptop computer
            ⏰ time clock
            📅 calendar
            📖 book books
            💡 idea ideas
            🎓 graduation graduate
            🔒 lock locked
            🧢 cap hat
            🛏️ bed bedtime
            🩹 hurt ouch
            💊 medicine pill
        """.trimIndent()
    }
}
