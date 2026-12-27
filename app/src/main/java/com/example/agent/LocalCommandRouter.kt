package com.example.agent

import com.example.device.DeviceControlHelper
import com.example.network.PromptBuilder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Pure, zero-token router for unambiguous local device controls and common
 * voice control phrases across English, Hinglish, Hindi, and major Indian languages.
 *
 * Ambiguous, negated, multi-step, or question utterances return null so they
 * fall through seamlessly to the AI agent.
 */
object LocalCommandRouter {

    sealed class LocalCommand {
        data class Torch(val mode: String) : LocalCommand()
        data class Volume(val direction: String) : LocalCommand()
        data class Brightness(
            val level: Int? = null,
            val delta: String = "",
            val auto: Boolean = false
        ) : LocalCommand()
        data class Dnd(val mode: String) : LocalCommand()
        data class Media(val command: String) : LocalCommand()
        data class Speaker(val mode: String) : LocalCommand()
        data class SettingsSection(val section: String) : LocalCommand()
        data class Camera(val mode: String) : LocalCommand()
        data class OpenApp(val target: String) : LocalCommand()
        data class UninstallApp(val target: String) : LocalCommand()
        data object Screenshot : LocalCommand()
        data object LockScreen : LocalCommand()
        data object Back : LocalCommand()
        data object Home : LocalCommand()
        data object Recents : LocalCommand()
        data object Notifications : LocalCommand()
        data object QuickSettings : LocalCommand()
        data object CurrentTime : LocalCommand()
        data object CurrentDate : LocalCommand()
    }

    val STOP_PHRASES = setOf(
        // English & Hinglish (used for cancelling confirmation prompts)
        "stop", "stop it", "cancel", "band karo", "bas", "chup",
        // Hindi (Devanagari)
        "बंद करो", "बस", "चुप", "रद्द करो", "कैंसल",
        // Bengali
        "বন্ধ করো", "থাক", "বাতিল করো",
        // Tamil
        "நிறுத்து", "போதும்", "ரத்து செய்",
        // Telugu
        "ఆపు", "చాలు", "రద్దు చేయి",
        // Marathi
        "बंद कर", "बंद करा", "पुरे",
        // Gujarati
        "બંધ કરો", "રદ કરો",
        // Punjabi
        "ਬੰਦ ਕਰੋ", "ਬੱਸ",
        // Kannada
        "ನಿಲ್ಲಿಸು", "ಸಾಕು",
        // Malayalam
        "നിർത്തൂ", "നിർത്തുക", "മതി",
        // Odia
        "ବନ୍ଦ କର", "ଥାଉ",
        // Urdu
        "بند کرو", "بس", "منسوخ کرو",
        // Assamese
        "বন্ধ কৰা",
        // Nepali
        "बन्द गर"
    )

    val PAUSE_PHRASES = setOf(
        // English & Hinglish
        "pause", "wait", "hold on", "ruko", "ruk", "ruk ja", "ruk jao", "roko",
        "thodi der ruko", "ruk jao thodi der",
        // Hindi
        "पॉज़", "रुको", "रुक", "रुक जाओ", "रोको", "थोड़ी देर रुको", "इंतज़ार करो", "रुकिए",
        // Bengali
        "বিরতি", "থামো", "একটু থামো",
        // Tamil
        "இடைநிறுத்து", "நில்லு", "கொஞ்சம் நில்லு",
        // Telugu
        "పాజ్", "ఆగండి", "కొంచెం ఆగండి",
        // Marathi
        "थांबव", "थांब", "थांबा", "थोडं थांब",
        // Gujarati
        "પોઝ", "રોકો", "થોભો", "થોભો થોડી વાર",
        // Punjabi
        "ਪੌਜ਼", "ਰੁਕੋ", "ਥੋੜ੍ਹਾ ਰੁਕੋ",
        // Kannada
        "ವಿರಾಮ", "ನಿಲ್ಲು", "ಸ್ವಲ್ಪ ನಿಲ್ಲು",
        // Malayalam
        "താൽക്കാലികമായി നിർത്തൂ",
        // Odia
        "ଅଟକ", "ଟିକେ ଅଟକ",
        // Urdu
        "وقفہ", "رکو", "رک جاؤ", "تھوڑی دیر رکو",
        // Assamese
        "ৰোখা", "অলপ ৰোখা",
        // Nepali
        "रोक", "रोक्नुहोस्", "एकछिन रोक"
    )

    val RESUME_PHRASES = setOf(
        // English & Hinglish
        "resume", "continue", "chalu karo", "aage badho", "phir se shuru", "start again",
        // Hindi
        "जारी रखो", "चालू करो", "आगे बढ़ो", "फिर से शुरू", "शुरू रखो",
        // Bengali
        "চালিয়ে যাও", "আবার শুরু করো",
        // Tamil
        "தொடர்", "தொடருங்கள்",
        // Telugu
        "కొనసాగించు", "మళ్ళీ ప్రారంభించు",
        // Marathi
        "पुढे जा", "सुरू ठेव", "चालू ठेव",
        // Gujarati
        "ચાલુ રાખો", "આગળ વધો",
        // Punjabi
        "ਜਾਰੀ ਰੱਖੋ", "ਚਾਲੂ ਰੱਖੋ",
        // Kannada
        "ಮುಂದುವರಿಸು", "ಮುಂದುವರಿಸಿ",
        // Malayalam
        "തുടരൂ", "തുടരുക",
        // Odia
        "ଚାଲୁ ରଖ",
        // Urdu
        "جاری رکھو", "آگے بڑھو",
        // Assamese
        "চলাই যোৱা",
        // Nepali
        "जारी राख", "अगाडि बढ"
    )

    val CONFIRM_APPROVE_PHRASES = setOf(
        "yes", "yeah", "yep", "ok", "okay", "sure", "approve", "confirm", "go ahead",
        "haan", "ha", "han", "ji", "theek hai", "thik hai", "kar do", "kardo",
        "call karo", "laga do", "bhej do", "reply karo",
        // Hindi
        "हां", "हाँ", "जी", "ठीक है", "कर दो", "भेज दो", "लगा दो",
        // Bengali
        "হ্যাঁ", "ঠিক আছে", "করো",
        // Tamil
        "ஆம்", "சரி", "செய்யுங்கள்",
        // Telugu
        "అవును", "సరే", "చేయి",
        // Marathi
        "हो", "होय", "ठीक आहे", "कर",
        // Gujarati
        "હા", "ઠીક છે", "કરી દો",
        // Punjabi
        "ਹਾਂ", "ਠੀਕ ਹੈ", "ਕਰ ਦਿਓ",
        // Kannada
        "ಹೌದು", "ಸರಿ", "ಮಾಡು",
        // Malayalam
        "അതെ", "ശരി", "ചെയ്യൂ",
        // Odia
        "ହଁ", "ଠିକ୍ ଅଛି",
        // Urdu
        "ہاں", "جی", "ٹھیک ہے", "کر دو",
        // Assamese
        "হয়", "ঠিক আছে",
        // Nepali
        "हुन्छ", "हो", "ठीक छ"
    )

    val CONFIRM_CANCEL_PHRASES = setOf(
        "no", "nope", "nah", "nahi", "nahin", "mat karo", "rehne do", "dont", "don't",
        // Hindi
        "नहीं", "मत करो", "रहने दो", "ना",
        // Bengali
        "না", "করো না", "থাক",
        // Tamil
        "வேண்டாம்", "இல்லை",
        // Telugu
        "వద్దు", "కాదు",
        // Marathi
        "नको", "नाही", "करू नको",
        // Gujarati
        "ના", "રહેવા દો", "નથી કરવું",
        // Punjabi
        "ਨਹੀਂ", "ਰਹਿਣ ਦਿਓ", "ਨਾ ਕਰੋ",
        // Kannada
        "ಬೇಡ", "ಇಲ್ಲ",
        // Malayalam
        "വേണ്ട", "ഇല്ല",
        // Odia
        "ନା", "ନାହିଁ",
        // Urdu
        "نہیں", "مت کرو", "رہنے دو",
        // Assamese
        "নহয়", "নালাগে",
        // Nepali
        "होइन", "पर्दैन", "नगर"
    )

    val CONFIRM_APPROVE_TOKENS = setOf(
        "yes", "yeah", "yep", "ok", "okay", "sure", "approve", "confirm",
        "haan", "ha", "han", "ji", "theek", "thik", "kardo",
        "हां", "हाँ", "जी", "ठीक",
        "হ্যাঁ", "ஆம்", "சரி", "అవును", "సరే", "हो", "होय", "હા", "ਹਾਂ", "ಹೌದು", "അതെ", "ହଁ", "ہاں", "হয়", "हुन्छ"
    )

    val CONFIRM_CANCEL_TOKENS = setOf(
        "no", "nope", "nah", "nahi", "nahin", "cancel", "stop", "ruko", "ruk", "mat", "dont", "don't",
        "नहीं", "मत", "रुक", "रुको",
        "না", "வேண்டாம்", "இல்லை", "వద్దు", "కాదు", "नको", "नाही", "ના", "ਨਹੀਂ", "ಬೇಡ", "ಇಲ್ಲ", "വേണ്ട", "ନା", "نہیں", "নহয়", "होइन"
    )

    private val MULTI_STEP_MARKERS = listOf(
        " and ", " then ", " after ", " also ", " before ", " aur ", " phir ", " fir ",
        " uske baad", " ke baad", " baad me", " तथा ", " और ", " फिर ", " उसके बाद",
        " एवं ", " এবং ", " তারপর ", " আৰু ", " তাৰ পাছত ", " மற்றும் ", " பின்னர் ", " మరియు ", " తర్వాత ",
        " પછી ", " અને ", " आणि ", " नंतर ", " ਤੇ ", " ਅਤੇ ", " ਫਿਰ ", " ಮತ್ತು ", " ನಂತರ ",
        " കൂടാതെ ", " പിന്നെ ", " ଏବଂ ", " ତାପରେ ", " र ", " पछि ", " اور ", " پھر ", " پوءِ "
    )

    private val NEGATION_WORDS = setOf(
        "not", "dont", "don't", "never", "mat", "nahi", "nahin",
        "मत", "नहीं", "ना", "नको", "नाही", "होइन", "नगर", "न", "मा",
        "নয়", "না", "নহয়", "নালাগে", "வேண்டாம்", "இல்லை", "వద్దు", "కాదు",
        "ના", "નથી", "ਨਹੀਂ", "ਨਾ", "ಬೇಡ", "ಇಲ್ಲ", "വേണ്ട", "ഇല്ല", "ନା", "ନାହିଁ",
        "نہیں", "مت", "نہ", "نه", "ᱱᱟ", "ꯅꯠꯇꯦ"
    )

    private val QUESTION_CONTAINS_MARKERS = listOf(
        "?", "check ", "કેવી રીતે", "का बरं", "का म्हणून"
    )

    private val QUESTION_WORDS = setOf(
        "kaise", "kyu", "kyon", "why", "how", "explain", "kahan", "where",
        "कैसे", "क्यों", "कहां", "कहाँ", "कब", "काहे", "कसरी", "किन",
        "কীভাবে", "কেন", "কোথায়", "কেনেকৈ", "কিয়",
        "எப்படி", "ஏன்", "எங்கே", "ఎలా", "ఎందుకు", "ఎక్కడ",
        "कसे", "कुठे", "કેમ", "ક્યાં",
        "ਕਿਵੇਂ", "ਕਿਉਂ", "ਕਿੱਥੇ", "ಹೇಗೆ", "ಏಕೆ", "ಎಲ್ಲಿ",
        "എങ്ങനെ", "എന്തുകൊണ്ട്", "എവിടെ", "କିପରି", "କାହିଁକି", "କେଉଁଠି",
        "کیسے", "کیوں", "کہاں", "کب", "ڪيئن", "ڇو"
    )

    private val TORCH_KEYWORDS = listOf(
        "torch", "flashlight", "flash light", "flash", "light on", "light off",
        "टॉर्च", "फ्लैशलाइट", "फ्लैश", "टार्च", "बत्ती",
        "টর্চ", "ফ্ল্যাশ", "ফ্ল্যাশলাইট", "টৰ্চ",
        "டார்ச்", "ஃபிளாஷ்", "பந்தம்",
        "టార్చ్", "ఫ్లాష్", "ఫ్లాష్‌లైట్",
        "ટોર્ચ", "ફ્લેશ", "ફ્લેશલાઇટ",
        "ਟਾਰਚ", "ਫਲੈਸ਼",
        "ಟಾರ್ಚ್", "ಫ್ಲ್ಯಾಶ್",
        "ടോർച്ച്", "ഫ്ലാഷ്",
        "ଟର୍ଚ୍ଚ", "ଫ୍ଲାସ୍",
        "ٹارچ", "فلیش", "فلیش لائٹ", "ٽارچ", "فليش",
        "ꯇꯣꯔꯆ", "ᱴᱚᱨᱪ"
    )

    private val VOLUME_KEYWORDS = listOf(
        "volume", "sound", "awaz", "awaaz", "aawaz",
        "वॉल्यूम", "वाल्यूम", "आवाज़", "आवाज", "साउंड", "ध्वनि",
        "ভলিউম", "আওয়াজ", "শব্দ",
        "வால்யூம்", "ஒலி", "சத்தம்",
        "వాల్యూమ్", "శబ్దం", "ధ్వని",
        "વોલ્યુમ", "અવાજ", "સાઉન્ડ",
        "ਵਾਲੀਅਮ", "ਆਵਾਜ਼", "ਅਵਾਜ਼",
        "ವಾಲಿಯಂ", "ವಾಲ್ಯೂಮ್", "ಧ್ವನಿ", "ಶಬ್ದ",
        "വോളിയം", "ശബ്ദം",
        "ଭଲ୍ୟୁମ୍", "ଶବ୍ଦ", "ଆୱାଜ୍",
        "والیوم", "آواز", "ساؤنڈ",
        "ꯚꯣꯂ꯭ꯌꯨꯝ", "ᱵᱷᱚᱞᱤᱭᱩᱢ"
    )

    private val BRIGHTNESS_KEYWORDS = listOf(
        "brightness", "roshni", "screen light",
        "ब्राइटनेस", "चमक", "रोशनी", "उजाला", "प्रकास", "प्रकाश", "तेजस्विता",
        "ব্রাইটনেস", "উজ্জ্বলতা", "আলো", "পোহৰ",
        "பிரைட்னஸ்", "வெளிச்சம்", "பிரகாசம்",
        "బ్రైట్", "బ్రైట్‌నెస్", "వెలుతురు",
        "બ્રાઇટનેસ", "તેજ", "પ્રકાશ",
        "ਬ੍ਰਾਈਟਨੈੱਸ", "ਚਮਕ", "ਰੋਸ਼ਨੀ",
        "ಬ್ರೈಟ್", "ಬ್ರೈಟ್‌ನೆಸ್", "ಬೆಳಕು",
        "ബ്രൈറ്റ്", "ബ്രൈറ്റ്നസ്", "വെളിച്ചം",
        "ବ୍ରାଇଟନେସ୍", "ଆଲୋକ", "ଉଜ୍ଜ୍ୱଳତା",
        "برائٹنس", "برائٹنیس", "روشنی", "چمک", "روشنائي",
        "ꯕ꯭ꯔꯥꯏꯠꯅꯦꯁ", "ᱵᱨᱟᱭᱤᱴᱱᱮᱥ"
    )

    private val DND_KEYWORDS = listOf(
        "dnd", "do not disturb", "silent mode", "disturb",
        "डीएनडी", "डू नॉट डिस्टर्ब", "साइलेंट मोड", "डिस्टर्ब",
        "ডিএনডি", "সাইলেন্ট মোড", "ডিস্টার্ব",
        "டிஎன்டி", "சைலண்ட் மோட்", "தொந்தரவு",
        "డిఎన్డి", "సైలెంట్ మోడ్",
        "ડીએનડી", "સાઇલેન્ટ મોડ",
        "ਡੀਐਨਡੀ", "ਸਾਈਲੈਂਟ ਮੋਡ",
        "ಡಿಎನ್‌ಡಿ", "ಸೈಲೆಂಟ್ ಮೋಡ್",
        "ഡിഎൻഡി", "സൈലന്റ് മോഡ്",
        "ଡିଏନଡି", "ସାଇଲେଣ୍ଟ ମୋଡ୍",
        "ڈی این ڈی", "سائلنٹ موڈ"
    )

    private val SPEAKER_KEYWORDS = listOf(
        "speakerphone", "loudspeaker", "speaker",
        "स्पीकर", "लाउडस्पीकर", "स्पीकरफोन",
        "স্পিকার", "লাউডস্পিকার",
        "ஸ்பீக்கர்", "லவுட்ஸ்பீக்கர்",
        "స్పీకర్", "లౌడ్ స్పీకర్",
        "સ્પીકર", "લાઉડસ્પીકર",
        "ਸਪੀਕਰ", "ਲਾਊਡਸਪੀਕਰ",
        "ಸ್ಪೀಕರ್", "ಲೌಡ್‌ಸ್ಪೀಕರ್",
        "സ്പീക്കർ", "ലൗഡ്‌സ്പീക്കർ",
        "ସ୍ପୀକର", "ଲାଉଡସ୍ପୀକର",
        "سپیکر", "اسپیکر", "لاؤڈ اسپیکر"
    )

    private val ON_VERBS = setOf(
        "on", "start", "enable", "turn on", "open", "chalu", "jala", "jalao", "lagao", "laga",
        "ऑन", "चालू", "जलाओ", "जला", "शुरू", "खोलो", "सुरू", "बाल",
        "খোলো", "চালু", "জ্বালাও", "অন", "জ্বালো", "জ্বলা",
        "ஆன்", "இயக்கு", "திற", "ஆரம்பி",
        "ఆన్", "ఆన్ చేయి", "ప్రారంభించు",
        "सुरू", "સુરુ", "ચાલુ", "ઓન", "ચાલુ કરો",
        "ਚਾਲੂ", "ਔਨ", "ਆਨ", "ਸ਼ੁਰੂ",
        "ಆನ್", "ಚಾಲೂ", "ಹಚ್ಚು",
        "ഓൺ", "ഓണാക്കൂ", "തുറക്കൂ",
        "ଅନ୍", "ଚାଲୁ", "ଜଳାଅ",
        "آن", "چالو", "جلاؤ", "شروع", "کول"
    )

    private val OFF_VERBS = setOf(
        "off", "stop", "disable", "turn off", "close", "band", "bujha", "bujhao", "hatao", "hata",
        "ऑफ", "बंद", "बन्द", "बुझाओ", "बुझा", "रोको",
        "বন্ধ", "অফ", "নেভাও", "থামাও",
        "ஆஃப்", "நிறுத்து", "மூடு", "அணை",
        "ఆఫ్", "ఆపు", "మూసివేయి",
        "બંધ", "ઓફ", "ਬੰਦ", "ਔਫ", "ਆਫ",
        "ಆಫ್", "ನಿಲ್ಲಿಸು", "ಮುಚ್ಚು",
        "ഓഫ്", "ഓഫാക്കൂ", "നിർത്തൂ",
        "ଅଫ୍", "ବନ୍ଦ", "ଲିଭାଅ",
        "بند", "آف", "بجھاؤ", "روکو"
    )

    private val UP_WORDS = setOf(
        "up", "increase", "raise", "high", "higher", "louder", "brighter", "max", "full",
        "badha", "badhao", "jyada", "zyada", "tej", "tez", "upar", "bhadao", "badao",
        "बढ़ाओ", "बढ़ा", "तेज", "ज्यादा", "ऊपर", "फुल", "अधिक", "माथि", "वधारो",
        "বাড়াও", "বেশি", "উপরে", "বঢ়াও", "বঢ়োৱা",
        "அதிகம்", "கூட்டு", "மேலே", "உயர்த்து",
        "పెంచు", "ఎక్కువ", "పైకి",
        "वाढव", "वाढवा", "जास्त",
        "વધારો", "વધુ", "ઉપર",
        "ਵਧਾਓ", "ਜ਼ਿਆਦਾ", "ਉੱਤੇ", "ਵੱਧ",
        "ಹೆಚ್ಚಿಸು", "ಜಾಸ್ತಿ", "ಮೇಲೆ",
        "കൂട്ടുക", "കൂടുതൽ", "മുകളിൽ",
        "ବଢ଼ାଅ", "ବେଶୀ", "ଉପର",
        "بڑھاؤ", "تیز", "زیادہ", "اوپر", "وڌايو"
    )

    private val DOWN_WORDS = setOf(
        "down", "decrease", "lower", "low", "dim", "softer", "quieter", "min",
        "kam", "ghata", "ghatao", "dheeme", "dhime", "neeche", "niche", "kum",
        "कम", "घटाओ", "धीमे", "नीचे", "कमी", "तल", "घटाउनुहोस्",
        "কমাও", "কম", "নিচে", "কমা", "তল",
        "குறை", "கீழே", "மெதுவாக",
        "తగ్గిం", "తగ్గించు", "తక్కువ", "కింద",
        "कमी", "खाली",
        "ઓછું", "ઘટાડો", "નીચે",
        "ਘਟਾਓ", "ਘੱਟ", "ਥੱਲੇ", "ਨੀਚੇ",
        "ಕಡಿಮೆ", "ಕೆಳಗೆ",
        "കുറയ്ക്കുക", "കുറവ്", "താഴെ",
        "କମାଅ", "କମ୍", "ତଳ",
        "کم", "گھٹاؤ", "نیچے", "آہستہ", "گھٽايو"
    )

    private val MUTE_WORDS = setOf(
        "mute", "silent", "silence", "chup", "shant", "zero",
        "म्यूट", "साइलेंट", "चुप", "शांत", "शान्त", "बन्द",
        "মিউট", "নীরব", "চুপ", "নিঃশব্দ",
        "மியூட்", "அமைதி",
        "మ్యూట్", "నిశ్శబ్దం",
        "મ્યૂટ", "શાંત",
        "ਮਿਊਟ", "ਚੁੱਪ", "ਸ਼ਾਂਤ",
        "ಮ್ಯೂಟ್", "ನಿಶ್ಯಬ್ದ",
        "മ്യൂട്ട്", "നിശബ്ദം",
        "ମ୍ୟୁଟ୍", "ନିରବ",
        "میوٹ", "خاموش", "چپ", "سائلنٹ"
    )

    private val AUTO_WORDS = setOf(
        "auto", "automatic",
        "ऑटो", "ऑटोमैटिक", "स्वचालित",
        "অটো", "অটোমেটিক", "স্বয়ংক্রিয়",
        "ஆட்டோ", "தானியங்கி",
        "ఆటో", "ఆటోమేటిక్",
        "ઓટો", "ઓટોમેટિક",
        "ਆਟੋ", "ਆਟੋਮੈਟਿਕ",
        "ಆಟೋ", "ಆಟೋಮ್ಯಾಟಿಕ್",
        "ഓട്ടോ", "ഓട്ടോമാറ്റിക്",
        "ଅଟୋ", "ଅଟୋମେଟିକ୍",
        "آٹو", "آٹومیٹک", "خودکار"
    )

    private val POLITE_PREFIXES = listOf(
        "please ", "plz ", "kindly ", "hey ", "ok ", "bhai ", "bro ",
        "कृपया ", "जरा ", "प्लीज ", "प्लीज़ ", "भाई ",
        "অনুগ্রহ করে ", "দয়া করে ", "தயவுசெய்து ", "దయచేసి ", "कृपया ",
        "મહેરબાની કરીને ", "ਕਿਰਪਾ ਕਰਕੇ ", "ದಯವಿಟ್ಟು ", "ദയവായി ", "ଦୟାକରି ", "براہ کرم ", "مہربانی "
    )

    private val OPEN_VERBS_PREFIX = listOf(
        "open ", "launch ", "start ", "run ", "kholo ", "khol ", "chalao ", "chalu karo ",
        "खोलो ", "खोलें ", "खोलिए ", "चलाओ ", "चालू करो ", "उघडा ", "उघड ",
        "খোলো ", "খুলুন ", "খোল ", "চালু করো ", "চালাও ",
        "திற ", "திறக்கவும் ", "తెరువు ", "తెరవండి ", "ತೆರೆ ", "ತೆರೆಯಿರಿ ", "തുറക്കൂ ", "തുറക്കുക ",
        "ખોલો ", "ਖੋਲ੍ਹੋ ", "ਖੋਲੋ ", "ଖୋଲ ", "ଖୋଲନ୍ତୁ ", "کھولو ", "کھولیں ", "کول ",
        "उद्घाटय ", "खोल्नुहोस् ", "ᱡᱷᱤᱡ ᱢᱮ ", "ꯍꯥꯡꯗꯣꯀꯎ "
    )

    private val OPEN_VERBS_SUFFIX = listOf(
        // Hinglish / English
        " kholo", " khol do", " khol", " chalao", " chalu karo", " chalu kar", " open karo", " open", " start karo", " launch karo",
        // Hindi / Dogri / Maithili / Bodo / Sanskrit
        " खोलो", " खोल दो", " खोलें", " खोलिए", " खोल", " चलाओ", " चालू करो", " चालू कर", " ओपन करो", " ओपन", " शुरू करो",
        " उद्घाटय", " उद्घाटयतु", " आरभस्व",
        // Marathi / Konkani
        " उघडा", " उघड", " सुरू करा", " चालू करा", " चालू कर",
        // Nepali
        " खोल्नुहोस्", " चलाउनुहोस्", " सुरु गर",
        // Bengali / Assamese / Manipuri-Bengali
        " খোলো", " খুলুন", " খোল", " খুলে দাও", " খুলে দিন", " ওপেন করো", " ওপেন", " চালু করো", " চালাও", " খোলা", " খোলক", " চলাওক", " চালু কৰা",
        // Gujarati
        " ખોલો", " ચલાવો", " ચાલુ કરો", " શરૂ કરો", " ઓપન કરો",
        // Punjabi
        " ਖੋਲ੍ਹੋ", " ਖੋਲੋ", " ਚਲਾਓ", " ਸ਼ੁਰੂ ਕਰੋ", " ਚਾਲੂ ਕਰੋ",
        // Odia
        " ଖୋଲ", " ଖୋଲନ୍ତୁ", " ଚାଲୁ କର", " ଓପନ୍ କର",
        // Tamil
        " திற", " திறக்கவும்", " திறந்து விடு", " இயக்கு", " ஓபன் செய்",
        // Telugu
        " తెరువు", " తెరవండి", " ఓపెన్ చేయి", " ప్రారంభించు",
        // Kannada
        " ತೆರೆ", " ತೆರೆಯಿರಿ", " ಓಪನ್ ಮಾಡು", " ಪ್ರಾರಂಭಿಸು",
        // Malayalam
        " തുറക്കൂ", " തുറക്കുക", " തുറക്ക്", " ആരംഭിക്കുക",
        // Urdu / Kashmiri / Sindhi
        " کھولو", " کھولیں", " کھول", " چلاؤ", " شروع کرو", " اوپن کرو", " کول", " چالو کر",
        // Manipuri (Meitei) & Santali (Ol Chiki)
        " ꯍꯥꯡꯗꯣꯀꯎ", " ꯍꯥꯡꯎ", " ᱡᱷᱤᱡ ᱢᱮ", " ᱡᱷᱤᱡ"
    )

    private val PRIORITY_APP_CANONICAL_MAP: Map<String, String> = buildMap {
        val yt = listOf(
            "youtube", "you tube", "yt",
            "यूट्यूब", "युट्यूब", "यू ट्यूब", "यूटुब", "युटुब",
            "ইউটিউব", "ইউ টিউব",
            "યૂટ્યુબ", "યુટ્યુબ", "યુ ટ્યુબ",
            "ਯੂਟਿਊਬ", "ਯੂ ਟਿਊਬ",
            "யூடியூப்", "யூ டியூப்",
            "యూట్యూబ్", "యూ ట్యూబ్",
            "ಯೂಟ್ಯೂಬ್", "ಯೂ ಟ್ಯೂಬ್",
            "യൂട്യൂബ്", "യൂ ട്യൂബ്",
            "ୟୁଟ୍ୟୁବ୍", "ୟୁଟ୍ୟୁବ",
            "یوٹیوب", "یو ٹیوب", "يوٽيوب", "يو ٽيوب",
            "ꯌꯨꯇ꯭ꯌꯨꯕ", "ᱤᱭᱩᱴᱤᱭᱩᱵ"
        )
        yt.forEach { put(it, "youtube") }

        val play = listOf(
            "play store", "playstore", "google play", "google play store",
            "प्ले स्टोर", "प्लेस्टोर", "पले स्टोर", "गूगल प्ले", "गूगल प्ले स्टोर",
            "প্লে স্টোর", "প্লেস্টোর", "প্লে ষ্টোর", "গুগল প্লে", "গুগল প্লে স্টোর",
            "પ્લે સ્ટોર", "પ્લેસ્ટોર", "ગૂગલ પ્લે", "ગૂગલ પ્લે સ્ટોર",
            "ਪਲੇ ਸਟੋਰ", "ਪਲੇਸਟੋਰ", "ਗੂਗਲ ਪਲੇ", "ਗੂਗਲ ਪਲੇ ਸਟੋਰ",
            "பிளே ஸ்டோர்", "பிளேஸ்டோர்", "கூகுள் பிளே", "கூகுள் பிளே ஸ்டோர்",
            "ప్లే స్టోర్", "ప్లేస్టోర్", "గూగుల్ ప్లే", "గూగుల్ ప్లే స్టోర్",
            "ಪ್ಲೇ ಸ್ಟೋರ್", "ಪ್ಲೇಸ್ಟೋರ್", "ಗೂಗಲ್ ಪ್ಲೇ",
            "പ്ലേ സ്റ്റോർ", "പ്ലേസ്റ്റോർ", "ഗൂഗിൾ പ্লে",
            "ପ୍ଲେ ଷ୍ଟୋର", "ପ୍ଲେ ଷ୍ଟୋର୍", "ଗୁଗଲ୍ ପ୍ଲେ",
            "پلے اسٹور", "پلے سٹور", "گوگل پلے", "پلي اسٽور", "گوگل پلي",
            "ꯄ꯭ꯂꯦ ꯁ꯭ꯇꯣꯔ", "ᱯᱞᱮ ᱥᱴᱳᱨ"
        )
        play.forEach { put(it, "play store") }

        val gmail = listOf(
            "gmail", "g mail", "g-mail", "google mail",
            "जीमेल", "जी मेल", "जी-मेल", "जिमेल",
            "জিমেইল", "জি মেইল", "জিমেল",
            "જીમેલ", "જી મેલ", "જીમેઇલ",
            "ਜੀਮੇਲ", "ਜੀ ਮੇਲ",
            "ஜிமெயில்", "ஜி மெயில்",
            "జీమెయిల్", "జీ మెయిల్",
            "ಜಿಮೇಲ್", "ಜಿ ಮೇಲ್",
            "ജിമെയിൽ", "ജി മെയിൽ",
            "ଜିମେଲ୍", "ଜିମେଲ", "ଜି ମେଲ୍",
            "جی میل", "جي ميل",
            "ꯖꯤꯃꯦꯜ", "ᱡᱤᱢᱮᱞ"
        )
        gmail.forEach { put(it, "gmail") }

        val email = listOf(
            "email", "e mail", "e-mail", "mail",
            "ईमेल", "ई मेल", "ई-मेल", "इमेल", "मेल",
            "ইমেইল", "ইমেল", "ই-মেইল", "মেইল",
            "ઈમેલ", "ઇમેલ", "ઈમેઈલ", "મેલ",
            "ਈਮੇਲ", "ਈ-ਮੇਲ", "ਮੇਲ",
            "இமெயில்", "மின்னஞ்சல்", "மெயில்",
            "ఈమెయిల్", "మెయిల్",
            "ಇಮೇಲ್", "ಮೇಲ್",
            "ഇമെയിൽ", "മെയിൽ",
            "ଇମେଲ୍", "ଇମେଲ", "ମେଲ୍",
            "ای میل", "میل", "اي ميل",
            "ꯏꯃꯦꯜ", "ᱤᱢᱮᱞ"
        )
        email.forEach { put(it, "email") }
    }

    private val CAMERA_BASE_WORDS = setOf(
        "camera", "cam",
        "कैमरा", "केमरा", "कॅमेरा", "क्यामेरा", "कामेरा",
        "ক্যামেরা", "কেমেৰা", "ক্যামেৰা",
        "કેમેરા", "કેમેરો",
        "ਕੈਮਰਾ",
        "கேமரா", "காமிரா",
        "కెమెరా",
        "ಕ್ಯಾಮೆರಾ",
        "ക്യാമറ", "കാമറ",
        "କ୍ୟାମେରା",
        "کیمرہ", "کیمرا", "کیمره", "ڪئميرا",
        "ꯀꯦꯃꯦꯔꯥ", "ᱠᱮᱢᱨᱟ"
    )

    private val CAMERA_SELFIE_PHRASES = setOf(
        "selfie", "selfie camera", "front camera", "selfie cam",
        "सेल्फी", "सेल्फी कैमरा", "फ्रंट कैमरा", "फ्रंट कॅमेरा", "सेल्फी कॅमेरा",
        "সেলফি", "সেলফি ক্যামেরা", "ফ্রন্ট ক্যামেরা", "চেলফি কেমেৰা",
        "સેલ્ફી", "સેલ્ફી કેમેરા", "ફ્રન્ટ કેમેરા",
        "ਸੈਲਫੀ", "ਸੈਲਫੀ ਕੈਮਰਾ", "ਫਰੰਟ ਕੈਮਰਾ",
        "செல்ஃபி", "செல்ஃபி கேமரா", "முன் கேமரா",
        "సెల్ఫీ", "సెల్ఫీ కెమెరా", "ఫ్రంట్ కెమెరా",
        "ಸೆಲ್ಫಿ", "ಸೆಲ್ಫೀ", "ಸೆಲ್ಫಿ ಕ್ಯಾಮೆರಾ", "ಫ್ರಂಟ್ ಕ್ಯಾಮೆರಾ",
        "സെൽഫി", "സെൽഫി ക്യാമറ", "ഫ്രണ്ട് ക്യാമറ",
        "ସେଲଫି", "ସେଲଫି କ୍ୟାମେରା",
        "سیلفی", "سیلفی کیمرہ", "فرنٹ کیمرہ", "سيلفي ڪئميرا"
    )

    private val CAMERA_VIDEO_PHRASES = setOf(
        "video camera", "record video", "video cam", "camcorder",
        "वीडियो कैमरा", "व्हिडिओ कॅमेरा", "भिडियो क्यामेरा",
        "ভিডিও ক্যামেরা", "ভিডিঅ' কেমেৰা",
        "વિડિયો કેમેરા", "વીડિયો કੈਮਰਾ",
        "வீடியோ கேமரா", "వీడియో కెమెరా",
        "ವೀಡಿಯೋ ಕ್ಯಾಮೆರಾ", "വീഡിയോ ക്യാമറ", "ଭିଡିଓ କ୍ୟାମେରା",
        "ویڈیو کیمرہ", "وڊيو ڪئميرا"
    )

    private val PERCENT_REGEX = Regex("(\\d{1,3})\\s*(%|percent|pratishat|प्रतिशत)?")

    fun normalize(raw: String): String {
        return raw.trim()
            .lowercase(Locale.ROOT)
            .replace(Regex("\\s+"), " ")
            .trimEnd('.', '!', '?', ',', '।', '۔')
            .trim()
    }

    fun matchesConfirmDecision(rawNormalized: String): Boolean? {
        val cleaned = normalize(rawNormalized)
        if (cleaned.isEmpty()) return null
        if (cleaned in CONFIRM_CANCEL_PHRASES || cleaned in STOP_PHRASES) return false
        if (cleaned in CONFIRM_APPROVE_PHRASES) return true
        val words = cleaned.split(Regex("[\\s,]+")).filter { it.isNotBlank() }
        if (words.isEmpty() || words.size > 4) return null
        if (words.any { it in CONFIRM_CANCEL_TOKENS }) return false
        if (words.any { it in CONFIRM_APPROVE_TOKENS }) return true
        return null
    }

    fun match(rawInput: String): LocalCommand? {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return null
        val text = normalize(trimmed)
        if (text.isEmpty()) return null

        // 1. Exact Time / Date queries (0 tokens, completely offline — allowed with '?')
        matchTimeOrDate(text)?.let { return it }

        // Preserve raw question mark check for all other commands
        if (trimmed.contains('?')) return null
        val words = text.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.size > 7) return null

        // Bail out immediately on multi-step requests or explanatory questions
        val padded = " $text "
        if (MULTI_STEP_MARKERS.any { padded.contains(it) }) return null
        if (QUESTION_CONTAINS_MARKERS.any { text.contains(it) } || words.any { it in QUESTION_WORDS }) return null

        // Bail out on negated device commands so AI handles nuanced phrasing accurately,
        // without misclassifying the literal "do not disturb" feature name as a negation.
        val negationCheckWords = text
            .replace(Regex("\\bdo\\s+not\\s+disturb\\b"), " ")
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }
        if (negationCheckWords.any { it in NEGATION_WORDS }) return null

        val stripped = stripPolitePrefix(text)

        // 2. Navigation / System instant commands
        matchSystemNavigation(stripped)?.let { return it }

        // 3. Brightness (before Torch so "screen light on" doesn't trigger flashlight)
        if (containsAny(stripped, BRIGHTNESS_KEYWORDS)) {
            if (words.any { it in AUTO_WORDS }) {
                return LocalCommand.Brightness(auto = true)
            }
            val pctMatch = PERCENT_REGEX.find(stripped)
            if (pctMatch != null) {
                val value = pctMatch.groupValues[1].toIntOrNull()?.coerceIn(0, 100)
                if (value != null) return LocalCommand.Brightness(level = value)
            }
            if (words.any { it in UP_WORDS }) return LocalCommand.Brightness(delta = "up")
            if (words.any { it in DOWN_WORDS }) return LocalCommand.Brightness(delta = "down")
            return LocalCommand.SettingsSection("display")
        }

        // 4. Torch / Flashlight
        if (containsAny(stripped, TORCH_KEYWORDS)) {
            val mode = resolveOnOffToggle(words, stripped)
            if (mode != null || words.size <= 2) {
                return LocalCommand.Torch(mode ?: "toggle")
            }
        }

        // 5. DND / Silent Mode
        if (containsAny(stripped, DND_KEYWORDS)) {
            val mode = resolveOnOffToggle(words, stripped) ?: "toggle"
            return LocalCommand.Dnd(mode)
        }

        // 6. Volume (before Speakerphone so "speaker volume up" adjusts volume)
        if (containsAny(stripped, VOLUME_KEYWORDS)) {
            if (words.any { it in MUTE_WORDS } || words.any { it in OFF_VERBS }) {
                return LocalCommand.Volume("mute")
            }
            if (words.any { it in UP_WORDS }) return LocalCommand.Volume("up")
            if (words.any { it in DOWN_WORDS }) return LocalCommand.Volume("down")
        }
        if (stripped in MUTE_WORDS || stripped == "mute phone" || stripped == "phone mute" || stripped == "phone silent") {
            return LocalCommand.Volume("mute")
        }

        // 7. Speakerphone
        if (containsAny(stripped, SPEAKER_KEYWORDS)) {
            val mode = resolveOnOffToggle(words, stripped) ?: "toggle"
            return LocalCommand.Speaker(mode)
        }

        // 8. Unambiguous Media control
        matchMediaControl(stripped)?.let { return it }

        // 9. Camera shortcuts (all 22 Indian languages + English/Hinglish)
        matchCamera(stripped)?.let { return it }

        // 10. Settings sections
        matchSettings(stripped)?.let { return it }

        // 11. Bare or verb-wrapped priority apps (YouTube, Play Store, Gmail, Email) across all 22 languages
        PRIORITY_APP_CANONICAL_MAP[stripped]?.let { canonical ->
            return LocalCommand.OpenApp(canonical)
        }

        // 11b. Direct "Uninstall <app>" / "<app> uninstall karo" (opens OS confirmation dialog)
        extractUninstallAppTarget(stripped)?.let { target ->
            val resolved = PRIORITY_APP_CANONICAL_MAP[target] ?: target
            return LocalCommand.UninstallApp(resolved)
        }

        // 12. Direct "Open <app>" / "<app> kholo" (executed only if exact app/alias resolves)
        extractOpenAppTarget(stripped)?.let { target ->
            PRIORITY_APP_CANONICAL_MAP[target]?.let { canonical ->
                return LocalCommand.OpenApp(canonical)
            }
            if (target.length in 2..32 && !target.contains("setting")) {
                return LocalCommand.OpenApp(target)
            }
        }

        return null
    }

    private fun matchTimeOrDate(text: String): LocalCommand? {
        val timeExact = setOf(
            "time", "time kya hai", "kya time hai", "kya time hua", "kya time hua hai",
            "abhi kitne baje", "abhi kitne baje hai", "abhi kitne baje hain", "kitne baje hai",
            "kitna baja hai", "time batao", "samay kya hai", "what time is it", "current time",
            "what is the time", "tell me the time",
            // Hindi / Marathi / Nepali / Dogri / Maithili / Konkani / Bodo / Sanskrit
            "टाइम क्या है", "अभी कितने बजे हैं", "कितने बजे हैं", "कितना बजा है", "समय क्या है", "टाइम बताओ",
            "वेळ काय झाली", "किती वाजले", "कति बज्यो", "समय कति भयो", "कः समयः",
            // Bengali / Assamese
            "কটা বাজে", "সময় কত", "এখন কটা বাজে", "কেতিয়া বাজিল", "সময় কিমান",
            // Gujarati / Punjabi / Odia
            "કેટલા વાગ્યા", "સમય શું થયો", "ਕਿੰਨੇ ਵੱਜੇ", "ਸਮਾਂ ਕੀ ਹੈ", "କେତେ ବାଜିଲା", "ସମୟ କେତେ",
            // Tamil / Telugu / Kannada / Malayalam
            "மணி என்ன", "நேரம் என்ன", "టైం ఎంత", "సమయం ఎంత", "ఎన్ని గంటలైంది",
            "ಟೈಮ್ ಎಷ್ಟು", "ಸಮಯ ಎಷ್ಟು", "എത്ര മണിയായി", "സമയം എത്രയായി",
            // Urdu / Kashmiri / Sindhi
            "ٹائم کیا ہے", "کتنے بجے ہیں", "وقت کیا ہوا", "ڪيترا بجا آهن"
        )
        if (text in timeExact) return LocalCommand.CurrentTime

        val dateExact = setOf(
            "date", "today date", "todays date", "today's date", "what is today's date",
            "what is todays date", "what date is it", "aaj ki date", "aaj ki date kya hai",
            "aaj kya tarikh hai", "aaj ka din kya hai", "date batao",
            // Hindi / Marathi / Nepali / Sanskrit
            "आज की तारीख", "आज क्या तारीख है", "आज की डेट क्या है", "तारीख क्या है", "डेट बताओ",
            "आजची तारीख काय", "आज कोणता वार", "आज कति गते", "आजको मिति",
            // Bengali / Assamese
            "আজকের তারিখ", "আজ কত তারিখ", "আজিৰ তাৰিখ",
            // Gujarati / Punjabi / Odia
            "આજની તારીખ", "તારીખ શું છે", "ਅੱਜ ਦੀ ਤਰੀਕ", "ਅੱਜ ਕੀ ਤਾਰੀਖ ਹੈ", "ଆଜିର ତାରିଖ",
            // Tamil / Telugu / Kannada / Malayalam
            "இன்று என்ன தேதி", "தேதி என்ன", "ఈరోజు తేదీ", "తేదీ ఎంత",
            "ಇವತ್ತಿನ ದಿನಾಂಕ", "ದಿನಾಂಕ ಎಷ್ಟು", "ഇന്നത്തെ തീയതി", "തീയതി എത്ര",
            // Urdu / Sindhi
            "آج کی تاریخ", "تاریخ کیا ہے", "اڄ جي تاريخ"
        )
        if (text in dateExact) return LocalCommand.CurrentDate
        return null
    }

    private fun matchSystemNavigation(text: String): LocalCommand? {
        return when (text) {
            in SCREENSHOT_PHRASES -> LocalCommand.Screenshot
            in LOCK_SCREEN_PHRASES -> LocalCommand.LockScreen
            in BACK_PHRASES -> LocalCommand.Back
            in HOME_PHRASES -> LocalCommand.Home
            in RECENTS_PHRASES -> LocalCommand.Recents
            in NOTIFICATIONS_PHRASES -> LocalCommand.Notifications
            in QUICK_SETTINGS_PHRASES -> LocalCommand.QuickSettings
            else -> null
        }
    }

    private fun matchMediaControl(text: String): LocalCommand? {
        return when (text) {
            in MEDIA_NEXT_PHRASES -> LocalCommand.Media("next")
            in MEDIA_PREV_PHRASES -> LocalCommand.Media("previous")
            in MEDIA_STOP_PHRASES -> LocalCommand.Media("stop")
            in MEDIA_PLAY_PHRASES -> LocalCommand.Media("play_pause")
            else -> null
        }
    }

    private fun matchCamera(text: String): LocalCommand? {
        if (text in CAMERA_SELFIE_PHRASES) return LocalCommand.Camera("selfie")
        if (text in CAMERA_VIDEO_PHRASES) return LocalCommand.Camera("video")
        if (text in CAMERA_BASE_WORDS) return LocalCommand.Camera("photo")

        val extracted = extractOpenAppTarget(text) ?: return null
        return when {
            extracted in CAMERA_SELFIE_PHRASES -> LocalCommand.Camera("selfie")
            extracted in CAMERA_VIDEO_PHRASES -> LocalCommand.Camera("video")
            extracted in CAMERA_BASE_WORDS -> LocalCommand.Camera("photo")
            else -> null
        }
    }

    private fun matchSettings(text: String): LocalCommand? {
        val hasOpenVerb = OPEN_VERBS_PREFIX.any { text.startsWith(it) } ||
            OPEN_VERBS_SUFFIX.any { text.endsWith(it) }
        val hasSettingWord = SETTINGS_WORDS.any { text.contains(it) }
        val asksSettings = hasSettingWord || hasOpenVerb
        if (!asksSettings) return null

        return when {
            WIFI_KEYWORDS.any { text.contains(it) } -> LocalCommand.SettingsSection("wifi")
            BLUETOOTH_KEYWORDS.any { text.contains(it) } -> LocalCommand.SettingsSection("bluetooth")
            DISPLAY_KEYWORDS.any { text.contains(it) } -> LocalCommand.SettingsSection("display")
            SOUND_SETTING_KEYWORDS.any { text.contains(it) } -> LocalCommand.SettingsSection("sound")
            BATTERY_KEYWORDS.any { text.contains(it) } -> LocalCommand.SettingsSection("battery")
            STORAGE_KEYWORDS.any { text.contains(it) } -> LocalCommand.SettingsSection("storage")
            ACCESSIBILITY_KEYWORDS.any { text.contains(it) } -> LocalCommand.SettingsSection("accessibility")
            hasSettingWord && (text in MAIN_SETTINGS_PHRASES || extractOpenAppTarget(text)?.let { it in SETTINGS_WORDS } == true) ->
                LocalCommand.SettingsSection("main")
            else -> null
        }
    }

    private fun stripPolitePrefix(text: String): String {
        for (prefix in POLITE_PREFIXES) {
            if (text.startsWith(prefix)) {
                val stripped = text.removePrefix(prefix).trim()
                if (stripped.isNotEmpty()) return stripped
            }
        }
        return text
    }

    private fun extractOpenAppTarget(text: String): String? {
        for (prefix in OPEN_VERBS_PREFIX) {
            if (text.startsWith(prefix)) {
                val candidate = text.removePrefix(prefix).trim()
                if (candidate.isNotEmpty() && candidate.split(" ").size <= 4) return candidate
            }
        }
        for (suffix in OPEN_VERBS_SUFFIX) {
            if (text.endsWith(suffix)) {
                val candidate = text.removeSuffix(suffix).trim()
                if (candidate.isNotEmpty() && candidate.split(" ").size <= 4) return candidate
            }
        }
        return null
    }

    private fun extractUninstallAppTarget(text: String): String? {
        var raw: String? = null
        for (prefix in UNINSTALL_VERBS_PREFIX) {
            if (text.startsWith(prefix)) {
                raw = text.removePrefix(prefix).trim()
                break
            }
        }
        if (raw == null) {
            for (suffix in UNINSTALL_VERBS_SUFFIX) {
                if (text.endsWith(suffix)) {
                    raw = text.removeSuffix(suffix).trim()
                    break
                }
            }
        }
        if (raw.isNullOrBlank()) return null
        val cleaned = raw
            .removeSuffix(" app")
            .removeSuffix(" को")
            .removeSuffix(" ko")
            .removePrefix("app ")
            .trim()
        if (cleaned.length !in 2..32 || cleaned.split(" ").size > 4) return null
        if (cleaned in DEICTIC_APP_TOKENS) return null
        if (cleaned.contains("setting")) return null
        return cleaned
    }

    private fun resolveOnOffToggle(words: List<String>, fullText: String): String? {
        val padded = " $fullText "
        val hasOn = words.any { it in ON_VERBS } ||
            padded.contains(" turn on ") ||
            padded.contains(" chalu ") ||
            padded.contains(" चालू ")
        val hasOff = words.any { it in OFF_VERBS } ||
            padded.contains(" turn off ") ||
            padded.contains(" band ") ||
            padded.contains(" बंद ")
        return when {
            hasOn && !hasOff -> "on"
            hasOff && !hasOn -> "off"
            else -> null
        }
    }

    private fun containsAny(text: String, keywords: List<String>): Boolean {
        return keywords.any { text.contains(it) }
    }

    fun formatCurrentTime(
        nowMs: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): String {
        val fmt = SimpleDateFormat("hh:mm a", Locale.ENGLISH).apply { this.timeZone = timeZone }
        return fmt.format(Date(nowMs))
    }

    fun formatCurrentDate(
        nowMs: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): String {
        return PromptBuilder.formatCurrentDateTime(nowMs, timeZone).substringBefore(" (")
    }

    /**
     * Checks if a raw target name resolves to an actual installed app or known alias.
     */
    fun canResolveInstalledApp(context: android.content.Context, target: String): String? {
        return DeviceControlHelper.findBestApp(context, target)?.packageName
    }

    private val SCREENSHOT_PHRASES = setOf(
        "screenshot", "take screenshot", "take a screenshot", "screenshot lo", "ss lo",
        "स्क्रीनशॉट", "स्क्रीनशॉट लो", "स्क्रीनशॉट ले लो", "स्क्रीनशॉट घ्या", "स्क्रीनशट",
        "স্ক্রিনশট", "স্ক্রিনশট নাও", "স্ক্ৰীণশ্বট",
        "ஸ்கிரீன்ஷாட்", "ஸ்கிரீன் ஷாட்", "ஸ்ரீன்ஷாட்",
        "స్క్రీన్ షాట్", "స్క్రీన్‌షాట్", "સ્ક્રીનશોટ", "સ્ક્રીનશૉટ",
        "ਸਕ੍ਰੀਨਸ਼ਾਟ", "ਸਕਰੀਨਸ਼ਾਟ", "ಸ್ಕ್ರೀನ್‌ಶಾಟ್", "ಸ್ಕ್ರೀನ್ ಶಾಟ್",
        "സ്ക്രീൻഷോട്ട്", "ସ୍କ୍ରିନସଟ୍", "ସ୍କ୍ରିନ୍‌ସଟ୍",
        "اسکرین شاٹ", "سکرین شاٹ", "اسڪرين شاٽ"
    )

    private val LOCK_SCREEN_PHRASES = setOf(
        "lock screen", "lock phone", "screen lock", "phone lock", "lock karo",
        "स्क्रीन लॉक", "फोन लॉक", "लॉक करो", "फोन लॉक करा", "स्क्रीन लॉक करा",
        "স্ক্রিন লক", "ফোন লক", "লক করো", "স্ক্ৰীণ লক",
        "ஸ்கிரீன் லாக்", "ஃபோன் லாக்", "స్క్రీన్ లాక్", "ఫోన్ లాక్",
        "સ્ક્રીન લોક", "ફોન લોક", "ਸਕ੍ਰੀਨ ਲੌਕ", "ਫੋਨ ਲੌਕ",
        "ಸ್ಕ್ರೀನ್ ಲಾಕ್", "ಫೋನ್ ಲಾಕ್", "സ്ക്രീൻ ലോക്ക്", "ഫോൺ ലോക്ക്",
        "ସ୍କ୍ରିନ୍ ଲକ୍", "اسکرین لاک", "فون لاک"
    )

    private val BACK_PHRASES = setOf(
        "back", "go back", "piche jao", "peeche jao", "wapas jao", "back jao",
        "पीछे जाओ", "वापस जाओ", "बैक", "मागे जा", "पछाडि जाउ", "पाछा जाओ",
        "পিছনে যাও", "ফিরে যাও", "ব্যাক", "পিছলৈ যোৱা",
        "பின்னால் போ", "திரும்பி போ", "பேக்", "వెనక్కి వెళ్ళు", "బ్యాక్",
        "પાછા જાઓ", "બેક", "ਪਿੱਛੇ ਜਾਓ", "ਬੈਕ", "ਵਾਪਸ ਜਾਓ",
        "ಹಿಂದಕ್ಕೆ ಹೋಗು", "ಬ್ಯಾಕ್", "തിരികെ പോകൂ", "ബാക്ക്",
        "ପଛକୁ ଯାଅ", "ବ୍ୟାକ୍", "پیچھے جاؤ", "واپس جاؤ", "بیک"
    )

    private val HOME_PHRASES = setOf(
        "home", "go home", "home screen", "home par jao", "home pe jao",
        "होम", "होम स्क्रीन", "होम पर जाओ", "होमवर जा", "मुख्य स्क्रीन",
        "হোম", "হোম স্ক্রিন", "হোম স্ক্ৰীণ",
        "ஹோம்", "ஹோம் ஸ்கிரீன்", "முகப்பு", "హోమ్", "హోమ్ స్క్రీన్",
        "હોમ", "હોમ સ્ક્રીન", "ਹੋਮ", "ਹੋਮ ਸਕ੍ਰੀਨ",
        "ಹೋಮ್", "ಹೋಮ್ ಸ್ಕ್ರೀನ್", "ഹോം", "ഹോം സ്ക്രീൻ",
        "ହୋମ୍", "ହୋମ୍ ସ୍କ୍ରିନ୍", "ہوم", "ہوم اسکرین"
    )

    private val RECENTS_PHRASES = setOf(
        "recents", "recent apps", "open recents", "show recents",
        "रीसेंट ऐप्स", "रीसेंट", "अलीकडील ॲप्स",
        "রিসেন্ট অ্যাপস", "রিসেন্ট", "ரீசென்ட்", "రీసెంట్ యాప్స్",
        "રીસન્ટ એપ્સ", "ਰੀਸੈਂਟ ਐਪਸ", "ರೀಸೆಂಟ್ ಆಪ್ಸ್", "റീസന്റ് ആപ്പ്സ്",
        "ରିସେଣ୍ଟ ଆପ୍ସ", "ریسینٹ ایپس", "حالیہ ایپس"
    )

    private val NOTIFICATIONS_PHRASES = setOf(
        "open notifications", "show notifications", "notifications", "notification dikhao", "notification kholo",
        "नोटिफिकेशन", "नोटिफिकेशन दिखाओ", "नोटिफिकेशन खोलो", "नोटिफिकेशन्स",
        "নোটিফিকেশন", "নোটিফিকেশন দেখাও", "নোটিফিকেশন খোলো",
        "நோட்டிபிகேஷன்", "அறிவிப்புகள்", "నోటిఫికేషన్స్", "నోటిఫికేషన్",
        "નોટિફિકેશન", "ਨੋਟੀਫਿਕੇਸ਼ਨ", "ನೋಟಿಫಿಕೇಶನ್", "നോട്ടിഫിക്കേഷൻ",
        "ନୋଟିଫିକେସନ୍", "نوٹیفکیشن", "نوٹیفیکیشنز"
    )

    private val QUICK_SETTINGS_PHRASES = setOf(
        "quick settings", "open quick settings", "control center",
        "क्विक सेटिंग्स", "কুইক সেটিংস", "குயிக் செட்டிங்ஸ்", "క్విక్ సెట్టింగ్స్",
        "ક્વિક સેટિંગ્સ", "ਕੁਇੱਕ ਸੈਟਿੰਗਜ਼", "ಕ್ವಿಕ್ ಸೆಟ್ಟಿಂಗ್ಸ್", "ക്വിക്ക് സെറ്റിംഗ്സ്",
        "କୁଇକ୍ ସେଟିଂସ୍", "کوئیک سیٹنگز"
    )

    private val MEDIA_NEXT_PHRASES = setOf(
        "next song", "next track", "next video", "agla gaana", "agla gana", "next gaana",
        "अगला गाना", "अगला गीत", "पुढचं गाणं", "अर्को गीत",
        "পরের গান", "পৰৱৰ্তী গান", "அடுத்த பாடல்", "తర్వాత పాట",
        "આગળનું ગીત", "ਅਗਲਾ ਗਾਣਾ", "ಮುಂದಿನ ಹಾಡು", "അടുത്ത പാട്ട്",
        "ପରବର୍ତ୍ତୀ ଗୀତ", "اگلا گانا"
    )

    private val MEDIA_PREV_PHRASES = setOf(
        "previous song", "previous track", "prev song", "pichla gaana", "pichla gana",
        "पिछला गाना", "पिछला गीत", "मागचं गाणं", "अघिल्लो गीत",
        "আগের গান", "আগৰ গান", "முந்தைய பாடல்", "முன் பாடல்", "మునుపటి పాట",
        "પાછળનું ગીત", "ਪਿਛਲਾ ਗਾਣਾ", "ಹಿಂದಿನ ಹಾಡು", "മുൻപത്തെ പാട്ട്",
        "ପୂର୍ବ ଗୀତ", "پچھلا گانا"
    )

    private val MEDIA_STOP_PHRASES = setOf(
        "pause music", "pause song", "stop music", "stop song", "gaana roko", "gana roko",
        "gaana band karo", "gana band karo",
        "गाना रोको", "गाना बंद करो", "म्यूजिक रोको", "गाणं थांबवा", "गीत रोक",
        "গান থামাও", "গান বন্ধ করো", "মিউজিক বন্ধ করো",
        "பாடலை நிறுத்து", "பாட்டை நிறுத்து", "పాట ఆపు", "సంగీతం ఆపు",
        "ગીત રોકો", "ગાણું બંધ કરો", "ਗਾਣਾ ਰੋਕੋ", "ਗਾਣਾ ਬੰਦ ਕਰੋ",
        "ಹಾಡು ನಿಲ್ಲಿಸು", "പാട്ട് നിർത്തൂ", "ଗୀତ ବନ୍ଦ କର", "گانا روکو", "گانا بند کرو"
    )

    private val MEDIA_PLAY_PHRASES = setOf(
        "play music", "resume music", "play song", "gaana chalao", "gana chalao",
        "गाना चलाओ", "म्यूजिक चलाओ", "गाणं लावा", "गीत बजाउ",
        "গান চালাও", "গান বাজাও", "பாடல் போடு", "పాట పెట్టు",
        "ગીત વગાડો", "ગાણું ચલાવો", "ਗਾਣਾ ਚਲਾਓ", "ಹಾಡು ಹಾಕು", "പാട്ട് വയ്ക്കൂ",
        "ଗୀତ ବଜାଅ", "گانا چلاؤ"
    )

    private val SETTINGS_WORDS = listOf(
        "setting", "settings",
        "सेटिंग", "सेटिंग्स", "सेटिंग्ज", "सेटिन",
        "সেটিং", "সেটিংস", "ছেটিং",
        "செட்டிங்", "செட்டிங்ஸ்", "அமைப்புகள்",
        "సెట్టింగ్", "సెట్టింగ్స్",
        "સેટિંગ", "સેટિંગ્સ",
        "ਸੈਟਿੰਗ", "ਸੈਟਿੰਗਜ਼",
        "ಸೆಟ್ಟಿಂಗ್", "ಸೆಟ್ಟಿಂಗ್ಸ್",
        "സെറ്റിംഗ്", "സെറ്റിംഗ്സ്", "ക്രമീകരണങ്ങൾ",
        "ସେଟିଂ", "ସେଟିଂସ୍",
        "سیٹنگ", "سیٹنگز", "سيٽنگ"
    )

    private val MAIN_SETTINGS_PHRASES = setOf(
        "open settings", "settings", "settings kholo", "setting kholo",
        "सेटिंग्स खोलो", "सेटिंग खोलो", "सेटिंग्स", "सेटिंग्ज उघडा", "सेटिङ खोल्नुहोस्",
        "সেটিংস খোলো", "সেটিং খোলো", "সেটিংস",
        "செட்டிங்ஸ் திற", "செட்டிங்ஸ்", "సెట్టింగ్స్ తెరువు", "సెట్టింగ్స్",
        "સેટિંગ્સ ખોલો", "સેટિંગ્સ", "ਸੈਟਿੰਗਜ਼ ਖੋਲ੍ਹੋ", "ਸੈਟਿੰਗ",
        "ಸೆಟ್ಟಿಂಗ್ಸ್ ತೆರೆ", "ಸೆಟ್ಟಿಂಗ್ಸ್", "സെറ്റിംഗ്സ് തുറക്കൂ", "സെറ്റിംഗ്സ്",
        "ସେଟିଂସ୍ ଖୋଲ", "ସେଟିଂସ୍", "سیٹنگز کھولو", "سیٹنگز"
    )

    private val WIFI_KEYWORDS = listOf(
        "wifi", "wi-fi", "वाईफाई", "वाई-फाई", "ওয়াইফাই", "ওয়াই-ফাই",
        "வைஃபை", "వైఫై", "વાયફાઇ", "ਵਾਈਫਾਈ", "ವೈಫೈ", "വൈഫൈ", "ୱାଇଫାଇ", "وائی فائی"
    )

    private val BLUETOOTH_KEYWORDS = listOf(
        "bluetooth", "ब्लूटूथ", "ব্লুটুথ", "புளூடூத்", "బ్లూటూత్",
        "બ્લૂટૂથ", "ਬਲੂਟੁੱਥ", "ಬ್ಲೂಟೂತ್", "ബ്ലൂടൂത്ത്", "ବ୍ଲୁଟୁଥ୍", "بلوٹوتھ"
    )

    private val DISPLAY_KEYWORDS = listOf(
        "display", "डिस्प्ले", "ডিসপ্লে", "டிஸ்பிளே", "డిస్ప్లే",
        "ડિસ્પ્લે", "ਡਿਸਪਲੇ", "ಡಿಸ್ಪ್ಲೇ", "ഡിസ്പ്ലേ", "ଡିସପ୍ଲେ", "ڈسپلے"
    )

    private val SOUND_SETTING_KEYWORDS = listOf(
        "sound setting", "sound settings", "साउंड सेटिंग", "সাউন্ড সেটিং",
        "சவுண்ட் செட்டிங்", "సౌండ్ సెట్టింగ్", "સાઉન્ડ સેટિંગ", "ਸਾਊਂਡ ਸੈਟਿੰਗ",
        "ಸೌಂಡ್ ಸೆಟ್ಟಿಂಗ್", "സൗണ്ട് സെറ്റിംഗ്", "ସାଉଣ୍ଡ ସେଟିଂ", "ساؤنڈ سیٹنگ"
    )

    private val BATTERY_KEYWORDS = listOf(
        "battery", "बैटरी", "बॅटरी", "ব্যাটারি", "பேட்டரி", "బ్యాటరీ",
        "બેટરી", "ਬੈਟਰੀ", "ಬ್ಯಾಟರಿ", "ബാറ്ററി", "ବ୍ୟାଟେରୀ", "بیٹری"
    )

    private val STORAGE_KEYWORDS = listOf(
        "storage", "स्टोरेज", "স্টোরেজ", "ஸ்டோரேஜ்", "స్టోరేజ్",
        "સ્ટોરેજ", "ਸਟੋਰੇਜ", "ಸ್ಟೋರೇಜ್", "സ്റ്റോറേജ്", "ଷ୍ଟୋରେଜ୍", "اسٹوریج"
    )

    private val ACCESSIBILITY_KEYWORDS = listOf(
        "accessibility", "एक्सेसिबिलिटी", "অ্যাক্সেসিবিলিটি", "ஆக்சஸபிலிட்டி", "యాక్సెసిబిలిటీ",
        "એક્સેસિબિલિટી", "ਐਕਸੈਸਿਬਿਲਟੀ", "ಆಕ್ಸೆಸಿಬಿಲಿಟಿ", "ആക്സസിബിലിറ്റി", "ଆକ୍ସେସିବିଲିଟି", "ایکسیسبیلٹی"
    )

    private val DEICTIC_APP_TOKENS = setOf(
        "this", "it", "that", "ye", "yah", "yeh", "is", "ise", "isko", "this one",
        "यह", "ये", "इस", "इसे", "इसको"
    )

    private val UNINSTALL_VERBS_PREFIX = listOf(
        "uninstall ", "remove app ", "delete app ",
        "अनइंस्टॉल ", "अनइंस्टाल ", "আনইনস্টল ", "அன்இன்ஸ்டால் ", "అన్‌ఇన్‌స్టాల్ ",
        "अनइन्स्टॉल ", "અનઇન્સ્ટોલ ", "ਅਨਇੰਸਟਾਲ ", "ಅನ್‌ಇನ್‌ಸ್ಟಾಲ್ ", "അൺഇൻസ്റ്റാൾ ", "ଅନଇନଷ୍ଟଲ ", "ان انسٹال "
    )

    private val UNINSTALL_VERBS_SUFFIX = listOf(
        " uninstall karo", " uninstall kar do", " uninstall kardo", " uninstall",
        " ko uninstall karo", " ko uninstall kar do", " ko uninstall kardo", " ko uninstall",
        " app uninstall karo", " app uninstall kar do", " app delete karo", " app delete kar do",
        " को अनइंस्टॉल कर दो", " को अनइंस्टॉल करो", " को अनइंस्टॉल",
        " अनइंस्टॉल कर दो", " अनइंस्टॉल करो", " अनइंस्टॉल",
        " अनइंस्टाल कर दो", " अनइंस्टाल करो",
        " আনইনস্টল করো", " আনইনস্টল", " ডিলিট করো",
        " அன்இன்ஸ்டால் செய்", " அன்இன்ஸ்டால்",
        " అన్‌ఇన్‌స్టాల్ చేయి", " అన్‌ఇన్‌స్టాల్",
        " अनइन्स्टॉल करा", " काढून टाका",
        " અનઇન્સ્ટોલ કરો", " અનઇન્સ્ટોલ",
        " ਅਨਇੰਸਟਾਲ ਕਰੋ", " ਅਨਇੰਸਟਾਲ",
        " ಅನ್‌ಇನ್‌ಸ್ಟಾಲ್ ಮಾಡಿ", " ಅನ್‌ಇನ್‌ಸ್ಟಾಲ್",
        " അൺഇൻസ്റ്റാൾ ചെയ്യൂ", " അൺഇൻസ്റ്റാൾ",
        " ଅନଇନଷ୍ଟଲ କର", " ଅନଇନଷ୍ଟଲ",
        " ان انسٹال کرو", " ان انسٹال"
    )
}
