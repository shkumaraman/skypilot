package com.example.network

/**
 * Local, zero-token multilingual keyword and synonym registry covering all 22
 * scheduled Indian languages supported by VoiceLanguageMode (+ English/Hinglish).
 *
 * Used exclusively on-device for RAG relevance scoring, smart tool selection,
 * and auto-screenshot (vision) triggering. Never appended directly to LLM prompts.
 */
object MultilingualKeywords {

    private val EXTRA_SCRIPT_SYNONYMS: Map<String, List<String>> by lazy {
        buildMap {
            fun add(terms: List<String>, targets: List<String>) {
                for (term in terms) {
                    val existing = this[term]
                    this[term] = if (existing == null) targets else (existing + targets).distinct()
                }
            }

            // Shared Devanagari (hi, mr, ne, kok, mai, doi, brx, sa, ks-Deva)
            add(
                listOf("कैलकुलेटर", "कैल्कुलेटर", "गणक", "हिसाब"),
                listOf("calculator", "calc", "plus", "add", "minus")
            )
            add(
                listOf("जोड़", "जोड़ो", "प्लस", "अधिक", "बेरीज", "जोड"),
                listOf("add", "plus", "calculator")
            )
            add(
                listOf("घटा", "घटाओ", "वजा", "कमी"),
                listOf("minus", "subtract", "calculator")
            )
            add(listOf("गुणा", "गुणन", "गुणाकार"), listOf("multiply", "calculator"))
            add(listOf("यूट्यूब", "यु ट्यूब"), listOf("youtube", "video", "play"))
            add(listOf("व्हाट्सएप", "व्हॉट्सॲप", "वॉट्सऐप"), listOf("whatsapp", "message", "chat", "send"))
            add(
                listOf("मैसेज", "संदेश", "निरोप", "मॅसेज", "खबर", "खबोर", "वार्ता"),
                listOf("message", "sms", "whatsapp", "send")
            )
            add(
                listOf("कॉल", "फ़ोन", "फोन", "दूरभाष", "सम्पर्क", "संपर्क", "लगाओ"),
                listOf("call", "phone", "dial", "contact")
            )
            add(listOf("नंबर", "क्रमांक", "अंक"), listOf("number", "phone", "call"))
            add(listOf("कैमरा", "कॅमेरा", "छायाचित्र"), listOf("camera", "photo", "selfie", "video"))
            add(listOf("फोटो", "तस्वीर", "चित्र", "छाया"), listOf("photo", "camera", "image", "gallery", "picture"))
            add(
                listOf("सेटिंग", "सेटिंग्स", "सेटिंग्ज", "विन्यास", "सुव्यवस्था"),
                listOf("settings", "wifi", "bluetooth", "display", "sound", "battery")
            )
            add(listOf("वाईफाई", "वायफाय", "वाईफ़ाई"), listOf("wifi", "settings", "internet"))
            add(listOf("ब्लूटूथ", "ब्लूटुथ"), listOf("bluetooth", "settings"))
            add(listOf("अलार्म", "गजर", "वेळ"), listOf("alarm", "clock", "wake"))
            add(listOf("टाइमर", "टायमर"), listOf("timer", "countdown"))
            add(listOf("टॉर्च", "फ्लैश", "बत्ती", "प्रकाश", "दिवो"), listOf("torch", "flashlight", "flash"))
            add(
                listOf("गाना", "गीत", "संगीत", "गाणे", "मेताइ", "गान"),
                listOf("music", "song", "media", "play", "audio")
            )
            add(
                listOf("आवाज", "आवाज़", "वॉल्यूम", "ध्वनि", "आवाजक"),
                listOf("volume", "sound", "mute", "unmute")
            )
            add(listOf("ब्राइटनेस", "चमक", "तेज"), listOf("brightness", "display", "screen"))
            add(listOf("नोटिफिकेशन", "सूचना", "अधिसूचना"), listOf("notification", "notifications"))
            add(
                listOf("याद", "स्मरण", "आठवण", "जतन", "सुरक्षित"),
                listOf("remember", "memory", "save", "fact")
            )
            add(listOf("भूल", "विसर", "हटाओ", "मिटाओ"), listOf("forget", "memory", "remove", "delete"))
            add(listOf("स्क्रीन", "पर्दा", "पटल"), listOf("screen", "screenshot", "summary", "read"))
            add(listOf("बैक", "पीछे", "मागे", "पछाडि", "परत"), listOf("back"))
            add(listOf("होम", "घर", "गृह", "मुख्य"), listOf("home"))
            add(listOf("बंद", "रोको", "थांब", "बन्द"), listOf("close", "off", "stop", "mute"))
            add(
                listOf("खोलो", "खॉलो", "खोल", "उघड", "उघडा", "खोल्नु", "खोलू", "उत्घाटय", "खेव", "खोळो"),
                listOf("open", "launch")
            )
            add(listOf("खोजो", "ढूंढो", "शोध", "शोधो", "सर्च"), listOf("search", "find", "web"))
            add(listOf("ईमेल", "मेल"), listOf("email", "mail", "gmail"))
            add(listOf("पता", "एड्रेस", "ठिकाण"), listOf("address"))

            // Bengali (bn) & Assamese (as) & Manipuri-Bengali (mni)
            add(listOf("খোলো", "খুলুন", "খোলা", "খোলক", "খোল", "হাংদোকউ"), listOf("open", "launch"))
            add(listOf("বন্ধ", "থেমে", "থামো", "থামুন", "থিং"), listOf("close", "off", "stop", "mute"))
            add(listOf("পেছনে", "ফিরে", "পিছনে", "পাছলৈ"), listOf("back"))
            add(listOf("হোম", "বাড়ি", "ঘৰ", "য়ুম"), listOf("home"))
            add(listOf("কল", "ফোন", "ডায়াল", "ফ'ন", "কল্"), listOf("call", "phone", "dial", "contact"))
            add(listOf("নম্বর", "নম্বৰ", "নাম্বার"), listOf("number", "phone", "call"))
            add(listOf("মেসেজ", "বার্তা", "খবর", "বাৰ্তা", "পাউ"), listOf("message", "sms", "whatsapp", "send"))
            add(listOf("হোয়াটসঅ্যাপ", "হোৱাটছএপ"), listOf("whatsapp", "message", "chat", "send"))
            add(listOf("ইউটিউব", "ইউটিউবত"), listOf("youtube", "video", "play"))
            add(listOf("ক্যামেরা", "কেমেৰা"), listOf("camera", "photo", "selfie", "video"))
            add(listOf("ছবি", "ফটো", "ফট'", "পিকচার", "ফোটো"), listOf("photo", "camera", "image", "gallery", "picture"))
            add(listOf("সেটিংস", "ছেটিংছ", "সেটিং"), listOf("settings", "wifi", "bluetooth", "display", "sound", "battery"))
            add(listOf("ওয়াইফাই", "ৱাইফাই"), listOf("wifi", "settings", "internet"))
            add(listOf("ব্লুটুথ", "ব্লুটুথ্"), listOf("bluetooth", "settings"))
            add(listOf("অ্যালার্ম", "এলাৰ্ম"), listOf("alarm", "clock", "wake"))
            add(listOf("টাইমার", "টাইমাৰ"), listOf("timer", "countdown"))
            add(listOf("টর্চ", "টৰ্চ", "ফ্ল্যাশ", "আলো", "পোহৰ"), listOf("torch", "flashlight", "flash"))
            add(listOf("গান", "সংগীত", "সঙ্গীত", "ঈশৈ"), listOf("music", "song", "media", "play", "audio"))
            add(listOf("ভলিউম", "শব্দ", "আওয়াজ", "মাত"), listOf("volume", "sound", "mute", "unmute"))
            add(listOf("ব্রাইটনেস", "উজ্জ্বলতা", "পোহৰত্ব"), listOf("brightness", "display", "screen"))
            add(listOf("নোটিফিকেশন", "নটিফিকেচন", "বিজ্ঞপ্তি"), listOf("notification", "notifications"))
            add(listOf("ক্যালকুলেটর", "কেলকুলেটৰ", "হিসাব"), listOf("calculator", "calc", "plus", "add", "minus"))
            add(listOf("খোঁজো", "সার্চ", "বিচাৰক", "অনুসন্ধান"), listOf("search", "find", "web"))
            add(listOf("মনে", "স্মৃতি", "নিংথো"), listOf("remember", "memory", "save", "fact"))
            add(listOf("ভুলে", "পাহৰা"), listOf("forget", "memory", "remove"))
            add(listOf("স্ক্রিন", "স্ক্ৰীন", "পর্দা"), listOf("screen", "screenshot", "summary", "read"))
            add(listOf("ইমেইল", "ইমেইল্"), listOf("email", "mail", "gmail"))
            add(listOf("ঠিকানা", "ঠিকনা"), listOf("address"))

            // Gujarati (gu)
            add(listOf("ખોલો", "ખોલ"), listOf("open", "launch"))
            add(listOf("બંધ", "રોકો"), listOf("close", "off", "stop", "mute"))
            add(listOf("પાછળ", "બેક"), listOf("back"))
            add(listOf("હોમ", "ઘર"), listOf("home"))
            add(listOf("કોલ", "ફોન", "ડાયલ"), listOf("call", "phone", "dial", "contact"))
            add(listOf("નંબર"), listOf("number", "phone", "call"))
            add(listOf("મેસેજ", "સંદેશો", "સંદેશ"), listOf("message", "sms", "whatsapp", "send"))
            add(listOf("વોટ્સએપ"), listOf("whatsapp", "message", "chat", "send"))
            add(listOf("યુટ્યુબ"), listOf("youtube", "video", "play"))
            add(listOf("કેમેરા", "કેમેરો"), listOf("camera", "photo", "selfie", "video"))
            add(listOf("ફોટો", "ચિત્ર", "તસવીર"), listOf("photo", "camera", "image", "gallery", "picture"))
            add(listOf("સેટિંગ", "સેટિંગ્સ"), listOf("settings", "wifi", "bluetooth", "display", "sound", "battery"))
            add(listOf("વાઇફાઇ", "વાયફાય"), listOf("wifi", "settings", "internet"))
            add(listOf("બ્લૂટૂથ"), listOf("bluetooth", "settings"))
            add(listOf("અલાર્મ"), listOf("alarm", "clock", "wake"))
            add(listOf("ટાઇમર"), listOf("timer", "countdown"))
            add(listOf("ટોર્ચ", "ફ્લેશ", "લાઇટ"), listOf("torch", "flashlight", "flash"))
            add(listOf("ગીત", "સંગીત", "ગાણું"), listOf("music", "song", "media", "play", "audio"))
            add(listOf("અવાજ", "વોલ્યુમ"), listOf("volume", "sound", "mute", "unmute"))
            add(listOf("બ્રાઇટનેસ", "તેજ"), listOf("brightness", "display", "screen"))
            add(listOf("નોટિફિકેશન", "સૂચના"), listOf("notification", "notifications"))
            add(listOf("કેલ્ક્યુલેટર", "હિસાબ"), listOf("calculator", "calc", "plus", "add", "minus"))
            add(listOf("શોધો", "સર્ચ"), listOf("search", "find", "web"))
            add(listOf("યાદ"), listOf("remember", "memory", "save", "fact"))
            add(listOf("ભૂલી", "કાઢો"), listOf("forget", "memory", "remove"))
            add(listOf("સ્ક્રીન"), listOf("screen", "screenshot", "summary", "read"))
            add(listOf("ઇમેઇલ", "મેઇલ"), listOf("email", "mail", "gmail"))
            add(listOf("સરનામું"), listOf("address"))

            // Punjabi / Gurmukhi (pa)
            add(listOf("ਖੋਲ੍ਹੋ", "ਖੋਲੋ", "ਖੋਲ"), listOf("open", "launch"))
            add(listOf("ਬੰਦ", "ਰੋਕੋ"), listOf("close", "off", "stop", "mute"))
            add(listOf("ਪਿੱਛੇ", "ਬੈਕ"), listOf("back"))
            add(listOf("ਹੋਮ", "ਘਰ"), listOf("home"))
            add(listOf("ਕਾਲ", "ਫੋਨ", "ਫ਼ੋਨ"), listOf("call", "phone", "dial", "contact"))
            add(listOf("ਨੰਬਰ"), listOf("number", "phone", "call"))
            add(listOf("ਮੈਸੇਜ", "ਸੁਨੇਹਾ", "ਸੰਦੇਸ਼"), listOf("message", "sms", "whatsapp", "send"))
            add(listOf("ਵਟਸਐਪ", "ਵਾਟਸਐਪ"), listOf("whatsapp", "message", "chat", "send"))
            add(listOf("ਯੂਟਿਊਬ"), listOf("youtube", "video", "play"))
            add(listOf("ਕੈਮਰਾ"), listOf("camera", "photo", "selfie", "video"))
            add(listOf("ਫੋਟੋ", "ਤਸਵੀਰ"), listOf("photo", "camera", "image", "gallery", "picture"))
            add(listOf("ਸੈਟਿੰਗ", "ਸੈਟਿੰਗਜ਼"), listOf("settings", "wifi", "bluetooth", "display", "sound", "battery"))
            add(listOf("ਵਾਈਫਾਈ"), listOf("wifi", "settings", "internet"))
            add(listOf("ਬਲੂਟੁੱਥ"), listOf("bluetooth", "settings"))
            add(listOf("ਅਲਾਰਮ"), listOf("alarm", "clock", "wake"))
            add(listOf("ਟਾਈਮਰ"), listOf("timer", "countdown"))
            add(listOf("ਟਾਰਚ", "ਫਲੈਸ਼", "ਬੱਤੀ"), listOf("torch", "flashlight", "flash"))
            add(listOf("ਗਾਣਾ", "ਗੀਤ", "ਸੰਗੀਤ"), listOf("music", "song", "media", "play", "audio"))
            add(listOf("ਆਵਾਜ਼", "ਵਾਲੀਅਮ"), listOf("volume", "sound", "mute", "unmute"))
            add(listOf("ਬ੍ਰਾਈਟਨੈੱਸ", "ਚਮਕ"), listOf("brightness", "display", "screen"))
            add(listOf("ਨੋਟੀਫਿਕੇਸ਼ਨ", "ਸੂਚਨਾ"), listOf("notification", "notifications"))
            add(listOf("ਕੈਲਕੁਲੇਟਰ"), listOf("calculator", "calc", "plus", "add", "minus"))
            add(listOf("ਲੱਭੋ", "ਸਰਚ", "ਖੋਜ"), listOf("search", "find", "web"))
            add(listOf("ਯਾਦ"), listOf("remember", "memory", "save", "fact"))
            add(listOf("ਭੁੱਲ"), listOf("forget", "memory", "remove"))
            add(listOf("ਸਕ੍ਰੀਨ"), listOf("screen", "screenshot", "summary", "read"))
            add(listOf("ਈਮੇਲ"), listOf("email", "mail", "gmail"))
            add(listOf("ਪਤਾ"), listOf("address"))

            // Odia (or)
            add(listOf("ଖୋଲ", "ଖୋଲନ୍ତୁ"), listOf("open", "launch"))
            add(listOf("ବନ୍ଦ", "ରୋକ"), listOf("close", "off", "stop", "mute"))
            add(listOf("ପଛକୁ", "ବ୍ୟାକ୍"), listOf("back"))
            add(listOf("ହୋମ୍", "ଘର"), listOf("home"))
            add(listOf("କଲ୍", "ଫୋନ୍", "ଡାଏଲ୍"), listOf("call", "phone", "dial", "contact"))
            add(listOf("ନମ୍ବର"), listOf("number", "phone", "call"))
            add(listOf("ମେସେଜ୍", "ବାର୍ତ୍ତା", "ସନ୍ଦେଶ"), listOf("message", "sms", "whatsapp", "send"))
            add(listOf("ହ୍ୱାଟ୍ସଆପ୍"), listOf("whatsapp", "message", "chat", "send"))
            add(listOf("ୟୁଟ୍ୟୁବ୍"), listOf("youtube", "video", "play"))
            add(listOf("କ୍ୟାମେରା"), listOf("camera", "photo", "selfie", "video"))
            add(listOf("ଫଟୋ", "ଛବି"), listOf("photo", "camera", "image", "gallery", "picture"))
            add(listOf("ସେଟିଂ", "ସେଟିଂସ୍"), listOf("settings", "wifi", "bluetooth", "display", "sound", "battery"))
            add(listOf("ୱାଇଫାଇ"), listOf("wifi", "settings", "internet"))
            add(listOf("ବ୍ଲୁଟୁଥ୍"), listOf("bluetooth", "settings"))
            add(listOf("ଆଲାର୍ମ"), listOf("alarm", "clock", "wake"))
            add(listOf("ଟାଇମର୍"), listOf("timer", "countdown"))
            add(listOf("ଟର୍ଚ୍ଚ", "ଫ୍ଲାସ୍", "ଆଲୋକ"), listOf("torch", "flashlight", "flash"))
            add(listOf("ଗୀତ", "ସଙ୍ଗୀତ"), listOf("music", "song", "media", "play", "audio"))
            add(listOf("ଭଲ୍ୟୁମ୍", "ଶବ୍ଦ"), listOf("volume", "sound", "mute", "unmute"))
            add(listOf("ବ୍ରାଇଟନେସ୍", "ଉଜ୍ଜ୍ୱଳତା"), listOf("brightness", "display", "screen"))
            add(listOf("ନୋଟିଫିକେସନ୍", "ସୂଚନା"), listOf("notification", "notifications"))
            add(listOf("କ୍ୟାଲକୁଲେଟର୍"), listOf("calculator", "calc", "plus", "add", "minus"))
            add(listOf("ଖୋଜ", "ସର୍ଚ୍ଚ"), listOf("search", "find", "web"))
            add(listOf("ମନେ", "ସ୍ମୃତି"), listOf("remember", "memory", "save", "fact"))
            add(listOf("ଭୁଲି"), listOf("forget", "memory", "remove"))
            add(listOf("ସ୍କ୍ରିନ୍"), listOf("screen", "screenshot", "summary", "read"))
            add(listOf("ଇମେଲ୍"), listOf("email", "mail", "gmail"))
            add(listOf("ଠିକଣା"), listOf("address"))

            // Tamil (ta)
            add(listOf("திற", "திறக்க", "திறவும்"), listOf("open", "launch"))
            add(listOf("மூடு", "நிறுத்து"), listOf("close", "off", "stop", "mute"))
            add(listOf("பின்னே", "பின்", "திரும்பு"), listOf("back"))
            add(listOf("முகப்பு", "ஹோம்"), listOf("home"))
            add(listOf("அழை", "கால்", "போன்", "ஃபோன்"), listOf("call", "phone", "dial", "contact"))
            add(listOf("எண்", "நம்பர்"), listOf("number", "phone", "call"))
            add(listOf("செய்தி", "மெசேஜ்", "குறுஞ்செய்தி"), listOf("message", "sms", "whatsapp", "send"))
            add(listOf("வாட்ஸ்அப்"), listOf("whatsapp", "message", "chat", "send"))
            add(listOf("யூடியூப்"), listOf("youtube", "video", "play"))
            add(listOf("கேமரா"), listOf("camera", "photo", "selfie", "video"))
            add(listOf("புகைப்படம்", "போட்டோ", "படம்"), listOf("photo", "camera", "image", "gallery", "picture"))
            add(listOf("அமைப்பு", "அமைப்புகள்", "செட்டிங்ஸ்"), listOf("settings", "wifi", "bluetooth", "display", "sound", "battery"))
            add(listOf("வைஃபை", "வைபை"), listOf("wifi", "settings", "internet"))
            add(listOf("ப்ளூடூத்"), listOf("bluetooth", "settings"))
            add(listOf("அலாரம்"), listOf("alarm", "clock", "wake"))
            add(listOf("டைமர்"), listOf("timer", "countdown"))
            add(listOf("டார்ச்", "விளக்கு", "ஃபிளாஷ்"), listOf("torch", "flashlight", "flash"))
            add(listOf("பாடல்", "பாட்டு", "இசை"), listOf("music", "song", "media", "play", "audio"))
            add(listOf("ஒலி", "சத்தம்", "வால்யூம்"), listOf("volume", "sound", "mute", "unmute"))
            add(listOf("பிரகாசம்", "வெளிச்சம்"), listOf("brightness", "display", "screen"))
            add(listOf("அறிவிப்பு", "அறிவிப்புகள்"), listOf("notification", "notifications"))
            add(listOf("கால்குலேட்டர்", "கணக்கு"), listOf("calculator", "calc", "plus", "add", "minus"))
            add(listOf("தேடு", "சர்ச்"), listOf("search", "find", "web"))
            add(listOf("நினைவில்", "நினைவு", "சேமி"), listOf("remember", "memory", "save", "fact"))
            add(listOf("மறந்து", "மற"), listOf("forget", "memory", "remove"))
            add(listOf("திரை", "ஸ்கிரீன்"), listOf("screen", "screenshot", "summary", "read"))
            add(listOf("மின்னஞ்சல்", "இமெயில்"), listOf("email", "mail", "gmail"))
            add(listOf("முகவரி"), listOf("address"))

            // Telugu (te)
            add(listOf("తెరువు", "ఓపెన్"), listOf("open", "launch"))
            add(listOf("మూసివేయి", "మూయండి", "ఆపు"), listOf("close", "off", "stop", "mute"))
            add(listOf("వెనుకకు", "బ్యాక్"), listOf("back"))
            add(listOf("హోమ్"), listOf("home"))
            add(listOf("కాల్", "ఫోన్"), listOf("call", "phone", "dial", "contact"))
            add(listOf("నంబర్", "సంఖ్య"), listOf("number", "phone", "call"))
            add(listOf("మెసేజ్", "సందేశం"), listOf("message", "sms", "whatsapp", "send"))
            add(listOf("వాట్సాప్"), listOf("whatsapp", "message", "chat", "send"))
            add(listOf("యూట్యూబ్"), listOf("youtube", "video", "play"))
            add(listOf("కెమెరా"), listOf("camera", "photo", "selfie", "video"))
            add(listOf("ఫోటో", "చిత్రం"), listOf("photo", "camera", "image", "gallery", "picture"))
            add(listOf("సెట్టింగ్స్", "సెట్టింగ్"), listOf("settings", "wifi", "bluetooth", "display", "sound", "battery"))
            add(listOf("వైఫై"), listOf("wifi", "settings", "internet"))
            add(listOf("బ్లూటూత్"), listOf("bluetooth", "settings"))
            add(listOf("అలారం"), listOf("alarm", "clock", "wake"))
            add(listOf("టైమర్"), listOf("timer", "countdown"))
            add(listOf("టార్చ్", "ఫ్లాష్", "లైట్"), listOf("torch", "flashlight", "flash"))
            add(listOf("పాట", "సంగీతం", "మ్యూజిక్"), listOf("music", "song", "media", "play", "audio"))
            add(listOf("వాల్యూమ్", "శబ్దం"), listOf("volume", "sound", "mute", "unmute"))
            add(listOf("బ్రైట్నెస్", "వెలుతురు"), listOf("brightness", "display", "screen"))
            add(listOf("నోటిఫికేషన్", "సూచన"), listOf("notification", "notifications"))
            add(listOf("క్యాలిక్యులేటర్"), listOf("calculator", "calc", "plus", "add", "minus"))
            add(listOf("వెతుకు", "సెర్చ్"), listOf("search", "find", "web"))
            add(listOf("గుర్తు", "సేవ్"), listOf("remember", "memory", "save", "fact"))
            add(listOf("మర్చిపో"), listOf("forget", "memory", "remove"))
            add(listOf("స్క్రీన్"), listOf("screen", "screenshot", "summary", "read"))
            add(listOf("ఇమెయిల్"), listOf("email", "mail", "gmail"))
            add(listOf("చిరునామా"), listOf("address"))

            // Kannada (kn)
            add(listOf("ತೆರೆ", "ತೆರೆಯಿರಿ", "ಓಪನ್"), listOf("open", "launch"))
            add(listOf("ಮುಚ್ಚು", "ನಿಲ್ಲಿಸು"), listOf("close", "off", "stop", "mute"))
            add(listOf("ಹಿಂದೆ", "ಬ್ಯಾಕ್"), listOf("back"))
            add(listOf("ಹೋಮ್", "ಮನೆ"), listOf("home"))
            add(listOf("ಕರೆ", "ಕಾಲ್", "ಫೋನ್"), listOf("call", "phone", "dial", "contact"))
            add(listOf("ನಂಬರ್", "ಸಂಖ್ಯೆ"), listOf("number", "phone", "call"))
            add(listOf("ಮೆಸೇಜ್", "ಸಂದೇಶ"), listOf("message", "sms", "whatsapp", "send"))
            add(listOf("ವಾಟ್ಸಾಪ್"), listOf("whatsapp", "message", "chat", "send"))
            add(listOf("ಯೂಟ್ಯೂಬ್"), listOf("youtube", "video", "play"))
            add(listOf("ಕ್ಯಾಮೆರಾ"), listOf("camera", "photo", "selfie", "video"))
            add(listOf("ಫೋಟೋ", "ಚಿತ್ರ"), listOf("photo", "camera", "image", "gallery", "picture"))
            add(listOf("ಸೆಟ್ಟಿಂಗ್ಸ್", "ಸೆಟ್ಟಿಂಗ್"), listOf("settings", "wifi", "bluetooth", "display", "sound", "battery"))
            add(listOf("ವೈಫೈ"), listOf("wifi", "settings", "internet"))
            add(listOf("ಬ್ಲೂಟೂತ್"), listOf("bluetooth", "settings"))
            add(listOf("ಅಲಾರಾಂ", "ಅಲಾರ್ಮ್"), listOf("alarm", "clock", "wake"))
            add(listOf("ಟೈಮರ್"), listOf("timer", "countdown"))
            add(listOf("ಟಾರ್ಚ್", "ಫ್ಲ್ಯಾಶ್", "ಬೆಳಕು"), listOf("torch", "flashlight", "flash"))
            add(listOf("ಹಾಡು", "ಸಂಗೀತ"), listOf("music", "song", "media", "play", "audio"))
            add(listOf("ವಾಲ್ಯೂಮ್", "ಶಬ್ದ"), listOf("volume", "sound", "mute", "unmute"))
            add(listOf("ಬ್ರೈಟ್ನೆಸ್", "ಹೊಳಪು"), listOf("brightness", "display", "screen"))
            add(listOf("ನೋಟಿಫಿಕೇಶನ್", "ಸೂಚನೆ"), listOf("notification", "notifications"))
            add(listOf("ಕ್ಯಾಲ್ಕುಲೇಟರ್"), listOf("calculator", "calc", "plus", "add", "minus"))
            add(listOf("ಹುಡುಕು", "ಸರ್ಚ್"), listOf("search", "find", "web"))
            add(listOf("ನೆನಪಿಡು", "ನೆನಪು"), listOf("remember", "memory", "save", "fact"))
            add(listOf("ಮರೆತು"), listOf("forget", "memory", "remove"))
            add(listOf("ಸ್ಕ್ರೀನ್", "ಪರದೆ"), listOf("screen", "screenshot", "summary", "read"))
            add(listOf("ಇಮೇಲ್"), listOf("email", "mail", "gmail"))
            add(listOf("ವಿಳಾಸ"), listOf("address"))

            // Malayalam (ml)
            add(listOf("തുറക്കുക", "തുറക്കൂ", "ഓപ്പൺ"), listOf("open", "launch"))
            add(listOf("അടയ്ക്കുക", "നിർത്തുക"), listOf("close", "off", "stop", "mute"))
            add(listOf("പിന്നിലേക്ക്", "ബാക്ക്"), listOf("back"))
            add(listOf("ഹോം"), listOf("home"))
            add(listOf("വിളിക്കുക", "കോൾ", "ഫോൺ"), listOf("call", "phone", "dial", "contact"))
            add(listOf("നമ്പർ"), listOf("number", "phone", "call"))
            add(listOf("മെസ്സേജ്", "സന്ദേശം"), listOf("message", "sms", "whatsapp", "send"))
            add(listOf("വാട്സ്ആപ്പ്"), listOf("whatsapp", "message", "chat", "send"))
            add(listOf("യൂട്യൂബ്"), listOf("youtube", "video", "play"))
            add(listOf("ക്യാമറ"), listOf("camera", "photo", "selfie", "video"))
            add(listOf("ഫോട്ടോ", "ചിത്രം"), listOf("photo", "camera", "image", "gallery", "picture"))
            add(listOf("സെറ്റിംഗ്സ്", "സെറ്റിംഗ്"), listOf("settings", "wifi", "bluetooth", "display", "sound", "battery"))
            add(listOf("വൈഫൈ"), listOf("wifi", "settings", "internet"))
            add(listOf("ബ്ലൂടൂത്ത്"), listOf("bluetooth", "settings"))
            add(listOf("അലാറം"), listOf("alarm", "clock", "wake"))
            add(listOf("ടൈമർ"), listOf("timer", "countdown"))
            add(listOf("ടോർച്ച്", "ഫ്ലാഷ്", "വെളിച്ചം"), listOf("torch", "flashlight", "flash"))
            add(listOf("പാട്ട്", "സംഗീതം"), listOf("music", "song", "media", "play", "audio"))
            add(listOf("വോളിയം", "ശബ്ദം"), listOf("volume", "sound", "mute", "unmute"))
            add(listOf("ബ്രൈറ്റ്നെസ്", "തെളിച്ചം"), listOf("brightness", "display", "screen"))
            add(listOf("നോട്ടിഫിക്കേഷൻ", "അറിയിപ്പ്"), listOf("notification", "notifications"))
            add(listOf("കാൽക്കുലേറ്റർ"), listOf("calculator", "calc", "plus", "add", "minus"))
            add(listOf("തിരയുക", "സെർച്ച്"), listOf("search", "find", "web"))
            add(listOf("ഓർമ്മ", "സേവ്"), listOf("remember", "memory", "save", "fact"))
            add(listOf("മറക്കുക"), listOf("forget", "memory", "remove"))
            add(listOf("സ്ക്രീൻ"), listOf("screen", "screenshot", "summary", "read"))
            add(listOf("ഇമെയിൽ"), listOf("email", "mail", "gmail"))
            add(listOf("വിലാസം"), listOf("address"))

            // Perso-Arabic: Urdu (ur), Sindhi (sd), Kashmiri-Arabic (ks)
            add(listOf("کھولو", "کھولیں", "کولھ"), listOf("open", "launch"))
            add(listOf("بند", "روکو"), listOf("close", "off", "stop", "mute"))
            add(listOf("پیچھے", "واپس", "پوئتي"), listOf("back"))
            add(listOf("ہوم", "گھر"), listOf("home"))
            add(listOf("کال", "فون", "ڪال"), listOf("call", "phone", "dial", "contact"))
            add(listOf("نمبر"), listOf("number", "phone", "call"))
            add(listOf("میسج", "پیغام", "پيغام", "ميسيج"), listOf("message", "sms", "whatsapp", "send"))
            add(listOf("واٹسایپ", "واٹس"), listOf("whatsapp", "message", "chat", "send"))
            add(listOf("یوٹیوب"), listOf("youtube", "video", "play"))
            add(listOf("کیمرہ", "کیمرا", "ڪئميرا"), listOf("camera", "photo", "selfie", "video"))
            add(listOf("تصویر", "فوٹو", "ڦوٽو"), listOf("photo", "camera", "image", "gallery", "picture"))
            add(listOf("سیٹنگ", "سیٹنگز", "سيٽنگ"), listOf("settings", "wifi", "bluetooth", "display", "sound", "battery"))
            add(listOf("وائیفائی", "وائيفائي"), listOf("wifi", "settings", "internet"))
            add(listOf("بلوٹوتھ"), listOf("bluetooth", "settings"))
            add(listOf("الارم"), listOf("alarm", "clock", "wake"))
            add(listOf("ٹائمر"), listOf("timer", "countdown"))
            add(listOf("ٹارچ", "فلیش", "بتی", "روشنی"), listOf("torch", "flashlight", "flash"))
            add(listOf("گانا", "موسیقی", "گیت", "گانو"), listOf("music", "song", "media", "play", "audio"))
            add(listOf("آواز", "والیوم"), listOf("volume", "sound", "mute", "unmute"))
            add(listOf("برائٹنس", "چمک"), listOf("brightness", "display", "screen"))
            add(listOf("نوٹیفکیشن", "اطلاع"), listOf("notification", "notifications"))
            add(listOf("کیلکولیٹر"), listOf("calculator", "calc", "plus", "add", "minus"))
            add(listOf("تلاش", "سرچ", "ڈھونڈو"), listOf("search", "find", "web"))
            add(listOf("یاد"), listOf("remember", "memory", "save", "fact"))
            add(listOf("بھول"), listOf("forget", "memory", "remove"))
            add(listOf("اسکرین", "اسڪرين", "سکرین"), listOf("screen", "screenshot", "summary", "read"))
            add(listOf("ایمیل", "ای میل"), listOf("email", "mail", "gmail"))
            add(listOf("پتہ", "پتو"), listOf("address"))

            // Santali / Ol Chiki (sat)
            add(listOf("ᱡᱷᱤᱡ"), listOf("open", "launch"))
            add(listOf("ᱵᱚᱸᱫᱽ"), listOf("close", "off", "stop", "mute"))
            add(listOf("ᱛᱟᱭᱚᱢ"), listOf("back"))
            add(listOf("ᱚᱲᱟᱜ"), listOf("home"))
            add(listOf("ᱯᱷᱳᱱ", "ᱠᱚᱞ"), listOf("call", "phone", "dial", "contact"))
            add(listOf("ᱮᱞ"), listOf("number", "phone", "call"))
            add(listOf("ᱠᱷᱚᱵᱚᱨ", "ᱢᱮᱥᱮᱡᱽ"), listOf("message", "sms", "whatsapp", "send"))
            add(listOf("ᱪᱤᱛᱟᱹᱨ", "ᱯᱷᱳᱴᱳ"), listOf("photo", "camera", "image", "gallery", "picture"))
            add(listOf("ᱥᱮᱨᱮᱧ"), listOf("music", "song", "media", "play", "audio"))
            add(listOf("ᱟᱲᱟᱝ"), listOf("volume", "sound", "mute", "unmute"))
            add(listOf("ᱢᱟᱨᱥᱟᱞ"), listOf("brightness", "torch", "flash", "screen"))
            add(listOf("ᱥᱮᱸᱫᱽᱨᱟ"), listOf("search", "find", "web"))
            add(listOf("ᱩᱭᱦᱟᱹᱨ"), listOf("remember", "memory", "save", "fact"))
            add(listOf("ᱦᱤᱲᱤᱧ"), listOf("forget", "memory", "remove"))

            // Manipuri / Meitei Mayek (mni)
            add(listOf("ꯍꯥꯡꯗꯣꯛ", "ꯍꯥꯡ"), listOf("open", "launch"))
            add(listOf("ꯊꯤꯡ", "ꯂꯣꯏ"), listOf("close", "off", "stop", "mute"))
            add(listOf("ꯃꯇꯨꯡ"), listOf("back"))
            add(listOf("ꯌꯨꯝ"), listOf("home"))
            add(listOf("ꯐꯣꯟ", "ꯀꯣꯜ"), listOf("call", "phone", "dial", "contact"))
            add(listOf("ꯄꯥꯎ", "ꯃꯦꯁꯦꯖ"), listOf("message", "sms", "whatsapp", "send"))
            add(listOf("ꯐꯣꯇꯣ", "ꯃꯃꯤ"), listOf("photo", "camera", "image", "gallery", "picture"))
            add(listOf("ꯏꯁꯩ"), listOf("music", "song", "media", "play", "audio"))
            add(listOf("ꯃꯥꯠ", "ꯈꯣꯟꯖꯦꯜ"), listOf("volume", "sound", "mute", "unmute"))
            add(listOf("ꯊꯤ"), listOf("search", "find", "web"))
            add(listOf("ꯅꯤꯡꯁꯤꯡ"), listOf("remember", "memory", "save", "fact"))
        }
    }

    val SYNONYMS: Map<String, List<String>> get() = EXTRA_SCRIPT_SYNONYMS

    val VISION_KEYWORDS: List<String> = listOf(
        // English & Hinglish
        "photo", "pic", "picture", "image", "img", "screenshot", "screen",
        "dekh", "dekho", "dikh", "dikha", "color", "colour", "rang",
        "icon", "logo", "map", "draw", "sketch", "paint", "doodle", "design",
        "chart", "graph", "diagram", "meme", "thumbnail", "poster", "banner",
        "gallery", "camera", "selfie", "edit", "crop", "filter", "blur", "zoom",
        "video", "reel", "qr", "barcode", "captcha", "padh", "read", "describe",
        "summarize", "summary", "kaisa", "kaisi", "kya hai", "kya likha",
        "look", "see", "watch", "visual", "face", "handwriting", "sign",
        // Devanagari (hi, mr, ne, kok, mai, doi, brx, sa, ks)
        "फोटो", "तस्वीर", "स्क्रीन", "देख", "दिख", "रंग", "चित्र", "ड्रॉ", "पढ़", "नक्शा", "बघ", "वाच", "हेर्नु",
        // Bengali & Assamese (bn, as, mni-Beng)
        "ছবি", "ফটো", "স্ক্রিন", "দেখ", "রং", "পড়", "আঁক", "স্ক্ৰীন", "ফট'", "পঢ়", "চাওক",
        // Gujarati (gu)
        "ફોટો", "તસવીર", "સ્ક્રીન", "જુઓ", "રંગ", "વાંચો", "ચિત્ર",
        // Punjabi (pa)
        "ਫੋਟੋ", "ਤਸਵੀਰ", "ਸਕ੍ਰੀਨ", "ਦੇਖੋ", "ਰੰਗ", "ਪੜ੍ਹੋ",
        // Odia (or)
        "ଫଟୋ", "ଛବି", "ସ୍କ୍ରିନ୍", "ଦେଖ", "ରଙ୍ଗ", "ପଢ଼",
        // Tamil (ta)
        "புகைப்படம்", "போட்டோ", "படம்", "திரை", "ஸ்கிரீன்", "பார்", "படி", "நிறம்",
        // Telugu (te)
        "ఫోటో", "చిత్రం", "స్క్రీన్", "చూడు", "చదువు", "రంగు",
        // Kannada (kn)
        "ಫೋಟೋ", "ಚಿತ್ರ", "ಸ್ಕ್ರೀನ್", "ನೋಡು", "ಓದು", "ಬಣ್ಣ",
        // Malayalam (ml)
        "ഫോട്ടോ", "ചിത്രം", "സ്ക്രീൻ", "കാണുക", "വായിക്കുക", "നിറം",
        // Perso-Arabic (ur, sd, ks)
        "تصویر", "فوٹو", "اسکرین", "اسڪرين", "سکرین", "دیکھ", "پڑھ", "رنگ",
        // Santali (sat) & Manipuri (mni-Mtei)
        "ᱪᱤᱛᱟᱹᱨ", "ᱧᱮᱞ", "ᱯᱟᱲᱦᱟᱣ", "ꯃꯃꯤ", "ꯌꯦꯡ", "ꯄꯥ"
    )

    /**
     * Destructive, account-exit, and financial button phrases across all 22 scheduled
     * Indian languages (grouped by script). Matched locally with zero prompt tokens.
     */
    val RISKY_TAP_PHRASES_INDIC: List<String> = listOf(
        // Devanagari (hi, mr, ne, kok, mai, doi, brx, sa, ks-Deva)
        "फैक्टरी रीसेट", "फ़ैक्टरी रीसेट", "फ़ैक्टरी डेटा", "सभी डेटा मिटा", "सर्व डेटा पुस", "सबै डेटा मेटा",
        "खाता हटा", "खाते हटा", "अकाउंट हटा", "अकाउंट डिलीट", "खाता मिटा", "खाते मिटव", "खाता डिलीट",
        "लॉग आउट", "लॉगआउट", "साइन आउट", "लॉगआऊट", "बाहेर पडा", "निर्गमन",
        "अनइंस्टॉल", "अनइन्स्टॉल", "काढून टाका",
        "डिलीट करें", "हटाएँ", "हटाएं", "मिटाएँ", "मिटाएं", "नष्ट करें", "पुसून टाका", "मेटाउनुहोस्", "हटाउनुहोस्",
        "भुगतान करें", "अभी भुगतान", "पेमेंट करें", "पैसे भेजें", "रुपये भेजें", "रकम भेजें", "धन भेजें", "पैसे पाठवा",
        "पे करा", "पैसे द्या", "भुक्तानी गर्नुहोस्", "पैसा पठाउनुहोस्", "राशि पठा",
        "अभी खरीदें", "खरीदें", "खरेदी करा", "ऑर्डर करें", "ऑर्डर द्या", "ऑर्डर पुष्टि", "ऑर्डर पक्का", "खरीदारी पूरी", "चेकआउट", "चेकआऊट",

        // Bengali & Assamese (bn, as, mni-Beng)
        "ফ্যাক্টরি রিসেট", "সব ডেটা মুছ", "সকলো ডেটা মচ", "অ্যাকাউন্ট মুছ", "একাউণ্ট মচ", "অ্যাকাউন্ট ডিলিট",
        "লগ আউট", "লগআউট", "সাইন আউট", "আনইনস্টল", "আনইনষ্টল",
        "মুছে ফেলুন", "মুছে ফেল", "মচি পেলাওক", "ডিলিট করুন", "ডিলিট কৰক",
        "পেমেন্ট করুন", "পরিশোধ করুন", "টাকা পাঠান", "টকা পঠিয়াওক", "অর্থ প্রদান",
        "এখনই কিনুন", "কিনুন", "অর্ডার করুন", "অৰ্ডাৰ কৰক", "চেকআউট", "ক্ৰয় কৰক",

        // Gujarati (gu)
        "ફેક્ટરી રીસેટ", "બધો ડેટા ભૂંસ", "બધો ડેટા કાઢ", "ખાતું કાઢ", "એકાઉન્ટ કાઢ", "એકાઉન્ટ ડિલીટ",
        "લોગ આઉટ", "લોગઆઉટ", "સાઇન આઉટ", "અનઇન્સ્ટોલ", "કાઢી નાખો", "ડિલીટ કરો",
        "ચૂકવણી કરો", "ચુકવણી કરો", "પેમેન્ટ કરો", "પૈસા મોકલો", "હમણાં ખરીદો", "ખરીદો", "ઓર્ડર કરો", "ચેકઆઉટ",

        // Punjabi / Gurmukhi (pa)
        "ਫੈਕਟਰੀ ਰੀਸੈਟ", "ਸਾਰਾ ਡੇਟਾ ਮਿਟਾ", "ਖਾਤਾ ਮਿਟਾ", "ਖਾਤਾ ਹਟਾ", "ਅਕਾਊਂਟ ਡਿਲੀਟ",
        "ਲਾਗ ਆਉਟ", "ਲਾਗਆਉਟ", "ਸਾਈਨ ਆਉਟ", "ਅਨਇੰਸਟੌਲ", "ਮਿਟਾਓ", "ਹਟਾਓ", "ਡਿਲੀਟ ਕਰੋ",
        "ਭੁਗਤਾਨ ਕਰੋ", "ਪੈਸੇ ਭੇਜੋ", "ਪੇਮੈਂਟ ਕਰੋ", "ਹੁਣੇ ਖਰੀਦੋ", "ਖਰੀਦੋ", "ਆਰਡਰ ਕਰੋ", "ਚੈੱਕਆਉਟ",

        // Odia (or)
        "ଫ୍ୟାକ୍ଟ୍ରି ରିସେଟ୍", "ସବୁ ଡାଟା ଲିଭ", "ସମସ୍ତ ତଥ୍ୟ ଲିଭ", "ଆକାଉଣ୍ଟ ଡିଲିଟ୍", "ଖାତା ଲିଭ",
        "ଲଗ୍ ଆଉଟ୍", "ଲଗଆଉଟ୍", "ସାଇନ୍ ଆଉଟ୍", "ଅନଇନଷ୍ଟଲ୍", "ଲିଭାନ୍ତୁ", "ଡିଲିଟ୍ କରନ୍ତୁ",
        "ପେମେଣ୍ଟ କରନ୍ତୁ", "ଟଙ୍କା ପଠାନ୍ତୁ", "ଅର୍ଥ ଦିଅନ୍ତୁ", "ବର୍ତ୍ତମାନ କିଣନ୍ତୁ", "କିଣନ୍ତୁ", "ଅର୍ଡର କରନ୍ତୁ", "ଚେକଆଉଟ୍",

        // Tamil (ta)
        "தொழிற்சாலை மீட்டமை", "அனைத்து தரவையும் அழி", "கணக்கை நீக்கு", "கணக்கு நீக்க",
        "வெளியேறு", "லாக் அவுட்", "சைன் அவுட்", "நிறுவல் நீக்கு", "நீக்கு", "அழி",
        "பணம் செலுத்து", "செலுத்துக", "பணம் அனுப்பு", "இப்போது வாங்கு", "வாங்கவும்", "ஆர்டர் செய்", "ஆர்டர் போடு", "செக்அவுட்",

        // Telugu (te)
        "ఫ్యాక్టరీ రీసెట్", "మొత్తం డేటా తొలగ", "అన్నీ తొలగించ", "ఖాతా తొలగ", "అకౌంట్ తొలగ",
        "లాగ్ అవుట్", "లాగౌట్", "సైన్ అవుట్", "అన్‌ఇన్‌స్టాల్", "తొలగించు", "చెరిపివేయి",
        "చెల్లించండి", "డబ్బు పంపండి", "ఇప్పుడే కొనండి", "కొనుగోలు చేయండి", "ఆర్డర్ చేయండి", "చెక్అవుట్",

        // Kannada (kn)
        "ಫ್ಯಾಕ್ಟರಿ ರೀಸೆಟ್", "ಎಲ್ಲಾ ಡೇಟಾ ಅಳಿಸ", "ಖಾತೆ ಅಳಿಸ", "ಅಕೌಂಟ್ ಅಳಿಸ",
        "ಲಾಗ್ ಔಟ್", "ಲಾಗೌಟ್", "ಸೈನ್ ಔಟ್", "ಅನ್‌ಇನ್‌ಸ್ಟಾಲ್", "ಅಳಿಸಿ", "ತೆಗೆದುಹಾಕಿ",
        "ಪಾವತಿಸಿ", "ಹಣ ಕಳುಹಿಸಿ", "ಈಗ ಖರೀದಿಸಿ", "ಖರೀದಿಸಿ", "ಆರ್ಡರ್ ಮಾಡಿ", "ಚೆಕ್‌ಔಟ್",

        // Malayalam (ml)
        "ഫാക്ടറി റീസെറ്റ്", "എല്ലാ ഡാറ്റയും മായ്ക്ക", "അക്കൗണ്ട് ഇല്ലാതാക്ക", "അക്കൗണ്ട് ഡിലീറ്റ്",
        "ലോഗ് ഔട്ട്", "ലോഗൗട്ട്", "സൈൻ ഔട്ട്", "അൺഇൻസ്റ്റാൾ", "ഇല്ലാതാക്കുക", "മായ്ക്കുക", "നീക്കം ചെയ്യുക",
        "പണമടയ്ക്കുക", "പണം അയയ്ക്കുക", "ഇപ്പോൾ വാങ്ങുക", "വാങ്ങുക", "ഓർഡർ ചെയ്യുക", "ചെക്ക്ഔട്ട്",

        // Perso-Arabic: Urdu (ur), Sindhi (sd), Kashmiri-Arabic (ks)
        "فیکٹری ری سیٹ", "تمام ڈیٹا مٹ", "سب ڊيٽا مٽ", "اکاؤنٹ حذف", "اکاؤنٹ مٹ", "اکائونٽ ختم",
        "لاگ آؤٹ", "لاگ آئوٽ", "سائن آؤٹ", "ان انسٹال", "حذف کریں", "مٹا دیں", "خارج کریں", "ختم ڪريو",
        "ادائیگی کریں", "رقم بھیجیں", "پیسے بھیجیں", "پئسا موڪليو", "ابھی خریدیں", "خریدیں", "آرڈر کریں", "چیک آؤٹ",

        // Santali / Ol Chiki (sat)
        "ᱢᱮᱴᱟᱣ", "ᱚᱪᱚᱜ", "ᱠᱟᱹᱣᱰᱤ ᱠᱩᱞ", "ᱠᱤᱨᱤᱧ", "ᱚᱰᱚᱠ",

        // Manipuri / Meitei Mayek (mni-Mtei)
        "ꯂꯧꯊꯣꯛ", "ꯃꯨꯠꯊꯠ", "ꯁꯦꯜ ꯊꯥ", "ꯊꯣꯛ",

        // Hinglish (Romanized)
        "paise bhejo", "paise bhejein", "bhugtan karein", "order karein", "hata dein", "mita dein", "account hatao"
    )

    val SAFE_TAP_PHRASE_EXCLUSIONS_INDIC: List<String> = listOf(
        "ऑर्डर इतिहास", "भुगतान इतिहास", "खरीद इतिहास", "पेमेंट हिस्ट्री", "ऑर्डर देखें", "मेरे ऑर्डर",
        "অর্ডার ইতিহাস", "পেমেন্ট ইতিহাস", "আমার অর্ডার", "অৰ্ডাৰ ইতিহাস",
        "ઓર્ડર ઇતિહાસ", "ચૂકવણી ઇતિહાસ", "મારા ઓર્ડર",
        "ਆਰਡਰ ਇਤਿਹਾਸ", "ਭੁਗਤਾਨ ਇਤਿહાਸ", "ਮੇਰੇ ਆਰਡਰ",
        "ଅର୍ଡର ଇତିହାସ", "ପେମେଣ୍ଟ ଇତିହାସ",
        "ஆர்டர் வரலாறு", "கட்டண வரலாறு", "எனது ஆர்டர்கள்",
        "ఆర్డర్ చరిత్ర", "చెల్లింపు చరిత్ర", "నా ఆర్డర్లు",
        "ಆರ್ಡರ್ ಇತಿಹಾಸ", "ಪಾವತಿ ಇತಿಹಾಸ", "ನನ್ನ ಆರ್ಡರ್",
        "ഓർഡർ ചരിത്രം", "പേയ്മെന്റ് ചരിത്രം",
        "آرڈر ہسٹری", "ادائیگی کی تاریخ", "میرے آرڈرز"
    )

    /**
     * Photo/video editing keywords across English, Hinglish, and major Indian scripts.
     * Used locally to enable high-res 1080p capture, coordinate grid overlay, smooth
     * zero-hold handle drag, and auto visual re-check on editing tasks.
     */
    val EDITING_KEYWORDS: List<String> = listOf(
        // English & Hinglish
        "crop", "trim", "cut", "split", "timeline", "slider", "handle", "corner",
        "straighten", "rotate", "flip", "perspective", "aspect", "ratio", "resize",
        "adjust", "filter", "color grade", "exposure", "contrast", "saturation",
        "brightness", "sharpness", "vignette", "blur", "mask", "keyframe", "layer",
        "scrub", "seek", "edit photo", "edit video", "retouch", "erase", "remove object",
        "background", "subject", "portrait", "kaat", "kaato", "ghuma", "seedha",
        "chamka", "dhundhla", "photo edit", "video edit",
        // Devanagari (hi, mr, ne, kok, mai, doi, brx, sa)
        "क्रॉप", "काट", "ट्रिम", "टाइमलाइन", "स्लाइडर", "घुमा", "रोटेट", "फ़िल्टर", "फिल्टर",
        "एडजस्ट", "सीधा", "धुंधला", "बैकग्राउंड", "अनुपात", "फोटो एडिट", "वीडियो एडिट",
        // Bengali & Assamese (bn, as)
        "ক্রপ", "ট্রিম", "টাইমলাইন", "স্লাইডার", "ঘোরা", "ফিল্টার", "অ্যাডজাস্ট", "ব্লার",
        // Gujarati (gu)
        "ક્રોપ", "ટ્રિમ", "ટાઇમલાઇન", "સ્લાઇડર", "ફેરવો", "ફિલ્ટર", "એડજસ્ટ",
        // Punjabi (pa)
        "ਕ੍ਰੌਪ", "ਟ੍ਰਿਮ", "ਟਾਈਮਲਾਈਨ", "ਸਲਾਈਡਰ", "ਘੁਮਾਓ", "ਫਿਲਟਰ", "ਐਡਜਸਟ",
        // Odia (or)
        "କ୍ରପ୍", "ଟ୍ରିମ୍", "ଟାଇମଲାଇନ୍", "ସ୍ଲାଇଡର୍", "ଫିଲ୍ଟର୍",
        // Tamil (ta)
        "கிராப்", "ட்ரிம்", "டைம்லைன்", "ஸ்லைடர்", "சுழற்று", "வடிகட்டி", "சரிசெய்",
        // Telugu (te)
        "క్రాప్", "ట్రిమ్", "టైమ్‌లైన్", "స్లైడర్", "తిప్పు", "ఫిల్టర్", "సర్దుబాటు",
        // Kannada (kn)
        "ಕ್ರಾಪ್", "ಟ್ರಿಮ್", "ಟೈಮ್‌ಲೈನ್", "ಸ್ಲೈಡರ್", "ತಿರುಗಿಸು", "ಫಿಲ್ಟರ್",
        // Malayalam (ml)
        "ക്രോപ്പ്", "ട്രിം", "ടൈംലൈൻ", "സ്ലൈഡർ", "തിരിക്കുക", "ഫിൽട്ടർ",
        // Perso-Arabic (ur, sd, ks)
        "کراپ", "ٹرم", "ٹائم لائن", "سلائیڈر", "گھماؤ", "فلٹر", "ایڈجسٹ",
        // Santali (sat) & Manipuri (mni-Mtei)
        "ᱜᱮᱫ", "ꯀꯛ", "ꯁꯦꯝ"
    )

    val EDITING_PACKAGE_HINTS: List<String> = listOf(
        "photos", "gallery", "snapseed", "picsart", "lightroom", "canva",
        "capcut", "lemon.lvoverseas", "vlognow", "vn.", "inshot", "kinemaster",
        "alight", "filmora", "powerdirector", "vsco", "meitu", "remini",
        "photoroom", "pixelcut", "photoshop", "editor", "videoeditor",
        "photoeditor", "retouch", "pixellab", "polish", "youcut", "vita"
    )
}
