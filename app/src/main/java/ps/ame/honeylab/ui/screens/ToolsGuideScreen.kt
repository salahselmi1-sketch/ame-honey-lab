package ps.ame.honeylab.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ps.ame.honeylab.R
import ps.ame.honeylab.ui.components.LabScaffold
import ps.ame.honeylab.ui.components.SectionCard
import ps.ame.honeylab.ui.theme.HoneyAmber
import ps.ame.honeylab.ui.theme.HoneyGold
import ps.ame.honeylab.util.AppLanguage
import ps.ame.honeylab.util.Bi

data class ToolGuide(
    val title: Bi, val materials: Bi, val dimensions: Bi, val assembly: Bi, val calibration: Bi,
    val usage: Bi, val errors: Bi, val accuracy: Bi, val lowCost: Bi, val draw: DrawScope.() -> Unit,
)

private val line = Color(0xFF555555)
private fun DrawScope.box(x: Float, y: Float, w: Float, h: Float, c: Color = line) = drawRect(c, Offset(x * size.width, y * size.height), Size(w * size.width, h * size.height), style = Stroke(3f))
private fun DrawScope.fill(x: Float, y: Float, w: Float, h: Float, c: Color) = drawRect(c, Offset(x * size.width, y * size.height), Size(w * size.width, h * size.height))
private fun DrawScope.ln(x0: Float, y0: Float, x1: Float, y1: Float, c: Color = line) = drawLine(c, Offset(x0 * size.width, y0 * size.height), Offset(x1 * size.width, y1 * size.height), 3f)
private fun DrawScope.phone(x: Float, y: Float) { fill(x, y, 0.12f, 0.08f, Color.DarkGray); drawCircle(Color.White, 6f, Offset((x + 0.06f) * size.width, (y + 0.04f) * size.height)) }

val toolGuides = listOf(
    ToolGuide(
        Bi("Optical inspection box", "صندوق الفحص البصري"),
        Bi("Opaque box (cardboard/plastic), matte white interior paper, LED strip 5000–6500 K (CRI ≥ 90), diffuser (baking paper or opal acrylic), phone holder, white reference card, black cloth.", "صندوق معتم (كرتون/بلاستيك)، ورق أبيض مطفأ للداخل، شريط LED بحرارة 5000–6500 كلفن ومؤشر تجسيد لون ≥ 90، ناشر ضوء (ورق زبدة أو أكريليك حليبي)، حامل هاتف، بطاقة مرجعية بيضاء، قماش أسود."),
        Bi("≈ 30 × 30 × 30 cm; camera hole 15 mm on top; sample stage 10 cm below lens; backlight window 10 × 10 cm.", "تقريباً 30×30×30 سم؛ فتحة كاميرا 15 ملم في الأعلى؛ منصة العينة على بعد 10 سم من العدسة؛ نافذة إضاءة خلفية 10×10 سم."),
        Bi("Line the interior with matte white; mount LEDs on side walls behind the diffuser; add a backlight panel under the stage for transmission photos; fix the phone holder so the lens is centred over the stage.", "بطّن الداخل بالأبيض المطفأ؛ ثبّت الـLED على الجدران الجانبية خلف الناشر؛ أضف لوح إضاءة خلفية أسفل المنصة لصور النفاذية؛ ثبّت حامل الهاتف بحيث تكون العدسة في مركز المنصة."),
        Bi("Photograph a colour chart in the box → Calibration centre › Colour. Photograph a ruler at stage height → Scale. Record light level → Light.", "صوّر لوحة ألوان داخل الصندوق ← مركز المعايرة › الألوان. صوّر مسطرة على مستوى المنصة ← المقياس. سجّل مستوى الإضاءة ← الإضاءة."),
        Bi("Use the same container, fill height and exposure lock for every sample; keep the white card in the reference frame.", "استخدم نفس الوعاء وارتفاع التعبئة وقفل التعريض لكل عينة؛ أبقِ البطاقة البيضاء داخل إطار المرجع."),
        Bi("Light leaks, reflections on glass, auto white balance drift, condensation, dirty container.", "تسرب الضوء، انعكاسات على الزجاج، تغير توازن الأبيض التلقائي، التكثف، اتساخ الوعاء."),
        Bi("Colour values are device-dependent; with calibration ΔE₀₀ residual typically 1–3. Not a spectrophotometer.", "قيم اللون تعتمد على الجهاز؛ مع المعايرة يكون الخطأ المتبقي ΔE₀₀ عادة 1–3. ليس بديلاً عن مطياف."),
        Bi("Shoe box + white printer paper + phone flash through baking paper.", "علبة أحذية + ورق طابعة أبيض + فلاش الهاتف عبر ورق الزبدة."),
    ) { box(0.2f, 0.25f, 0.6f, 0.6f); fill(0.22f, 0.27f, 0.04f, 0.56f, HoneyGold); fill(0.74f, 0.27f, 0.04f, 0.56f, HoneyGold); fill(0.42f, 0.6f, 0.16f, 0.2f, HoneyAmber); phone(0.44f, 0.15f); ln(0.5f, 0.23f, 0.5f, 0.58f, Color.LightGray) },
    ToolGuide(
        Bi("Flow test platform (inclined plane)", "منصة اختبار التدفق"),
        Bi("Glass or acrylic plate, adjustable hinge/stand, millimetre scale strip, syringe (5–10 mL) without needle, thermometer, level.", "لوح زجاج أو أكريليك، مفصل/حامل قابل للضبط، شريط مقياس مليمتري، حقنة 5–10 مل بلا إبرة، ميزان حرارة، ميزان استواء."),
        Bi("Plate 30 × 10 cm; start line 3 cm from top; angle 20–45°; scale along 20 cm.", "اللوح 30×10 سم؛ خط البداية 3 سم من الأعلى؛ الزاوية 20–45°؛ مقياس بطول 20 سم."),
        Bi("Fix the scale on the plate edge; mount the phone above, parallel to the plate; place the phone flat on the plate to read the angle before filming.", "ثبّت المقياس على حافة اللوح؛ ثبّت الهاتف فوقه موازياً للوح؛ ضع الهاتف مسطحاً على اللوح لقراءة الزاوية قبل التصوير."),
        Bi("Angle: Calibration › Angle on a level surface. Reference run: same volume and angle with a reference honey (optionally of known viscosity).", "الزاوية: مركز المعايرة › الزوايا على سطح مستوٍ. التجربة المرجعية: نفس الحجم والزاوية بعسل مرجعي (ويفضل معلوم اللزوجة)."),
        Bi("Film the empty plate for 1 s, then dispense the fixed volume at the start line; keep filming until the front passes 15 cm.", "صوّر اللوح فارغاً لثانية ثم اسكب الحجم الثابت عند خط البداية؛ استمر حتى تتجاوز الجبهة 15 سم."),
        Bi("Different volume, temperature differences (viscosity changes strongly with temperature), dirty plate, phone not parallel.", "اختلاف الحجم، فروق الحرارة (اللزوجة تتغير بشدة مع الحرارة)، اتساخ اللوح، عدم توازي الهاتف."),
        Bi("Relative index only unless a reference of known viscosity is used; repeatability typically 5–15 %.", "مؤشر نسبي فقط ما لم يُستخدم مرجع معلوم اللزوجة؛ التكرارية عادة 5–15%."),
        Bi("Picture-frame glass + books to set the angle + printed ruler.", "زجاج إطار صور + كتب لضبط الزاوية + مسطرة مطبوعة."),
    ) { ln(0.1f, 0.8f, 0.9f, 0.4f); ln(0.1f, 0.8f, 0.9f, 0.8f); ln(0.9f, 0.4f, 0.9f, 0.8f); fill(0.2f, 0.71f, 0.25f, 0.04f, HoneyAmber); phone(0.44f, 0.15f) },
    ToolGuide(
        Bi("Phone holder", "حامل الهاتف"),
        Bi("Adjustable phone clamp or 3D-printed cradle, rigid arm (aluminium profile or wood), bolts, rubber pads.", "ملقط هاتف قابل للضبط أو مهد مطبوع ثلاثي الأبعاد، ذراع صلب (ألمنيوم أو خشب)، براغي، وسائد مطاطية."),
        Bi("Lens-to-sample distance fixed (e.g. 10 cm or 20 cm); arm length 25–35 cm.", "مسافة ثابتة بين العدسة والعينة (مثلاً 10 أو 20 سم)؛ طول الذراع 25–35 سم."),
        Bi("Mount rigidly; mark the phone position so it can be repeated; avoid any wobble.", "ثبّته بصلابة؛ علّم موضع الهاتف لإمكانية التكرار؛ تجنب أي اهتزاز."),
        Bi("Repeat scale calibration whenever the distance or phone changes.", "أعد معايرة المقياس كلما تغيرت المسافة أو الهاتف."),
        Bi("Use the smart camera: it blocks capture when the phone moves.", "استخدم الكاميرا الذكية: تمنع الالتقاط عند حركة الهاتف."),
        Bi("Vibration, tilted phone, changed zoom level.", "الاهتزاز، ميل الهاتف، تغيير مستوى التكبير."),
        Bi("Position repeatability determines scale accuracy (≈1 % per 1 mm at 10 cm).", "تكرار الموضع يحدد دقة المقياس (≈1% لكل 1 ملم عند 10 سم)."),
        Bi("Selfie-stick clamp tied to a chair or stacked boxes.", "ملقط عصا السيلفي مربوط على كرسي أو صناديق مكدسة."),
    ) { ln(0.3f, 0.9f, 0.3f, 0.2f); ln(0.3f, 0.2f, 0.6f, 0.2f); phone(0.55f, 0.2f); fill(0.5f, 0.75f, 0.2f, 0.12f, HoneyAmber) },
    ToolGuide(
        Bi("Air-bubble test tube", "أنبوب اختبار الفقاعة"),
        Bi("Clear glass tube with flat stopper (inner diameter 10–16 mm, length 15–20 cm), mm scale, syringe to create a bubble, white backlight.", "أنبوب زجاجي شفاف بسدادة مسطحة (قطر داخلي 10–16 ملم وطول 15–20 سم)، مقياس مليمتري، حقنة لإنشاء الفقاعة، إضاءة خلفية بيضاء."),
        Bi("Fill to 1 cm below the stopper leaving a fixed air volume; scale over 10 cm in the middle.", "املأ حتى 1 سم تحت السدادة مع حجم هواء ثابت؛ مقياس 10 سم في الوسط."),
        Bi("Mount vertically (check with the phone level) in front of the backlight; phone at fixed distance.", "ثبّته عمودياً (تحقق بميزان الهاتف) أمام الإضاءة الخلفية؛ الهاتف على مسافة ثابتة."),
        Bi("Run with a reference liquid of known viscosity in the same tube → Viscosity lab › Save as calibration.", "شغّل التجربة بسائل مرجعي معلوم اللزوجة في نفس الأنبوب ← مختبر اللزوجة › حفظ كمعايرة."),
        Bi("Invert the tube quickly, start recording; mark two scale lines in the first frame.", "اقلب الأنبوب بسرعة وابدأ التسجيل؛ حدد خطين على المقياس في الإطار الأول."),
        Bi("Bubble touching the wall, different bubble size than in calibration, temperature drift.", "التصاق الفقاعة بالجدار، اختلاف حجم الفقاعة عن المعايرة، تغير الحرارة."),
        Bi("Relative after calibration; ±10–20 % typical.", "نسبي بعد المعايرة؛ ±10–20% عادة."),
        Bi("Glass spice jar or a clear medicine vial.", "مرطبان توابل زجاجي أو قارورة دواء شفافة."),
    ) { box(0.42f, 0.1f, 0.16f, 0.8f); fill(0.43f, 0.2f, 0.14f, 0.69f, HoneyAmber); drawCircle(Color.White, 12f, Offset(0.5f * size.width, 0.5f * size.height)) },
    ToolGuide(
        Bi("Falling-ball tube", "أنبوب اختبار سقوط الكرة"),
        Bi("Clear tube (inner diameter ≥ 10× ball diameter recommended), steel bearing balls 2–4 mm (known diameter and density 7.8 g/cm³), tweezers, mm scale, thermometer.", "أنبوب شفاف (يفضل قطر داخلي ≥ 10 أضعاف قطر الكرة)، كرات فولاذية 2–4 ملم معلومة القطر والكثافة 7.8 غ/سم³، ملقط، مقياس مليمتري، ميزان حرارة."),
        Bi("Tube ≥ 25 cm; ignore the first 5 cm (acceleration); measuring zone 10–15 cm.", "الأنبوب ≥ 25 سم؛ تجاهل أول 5 سم (التسارع)؛ منطقة القياس 10–15 سم."),
        Bi("Mount vertically with backlight; mark the measuring zone.", "ثبّته عمودياً مع إضاءة خلفية؛ علّم منطقة القياس."),
        Bi("Verify with a reference oil/standard of known viscosity; measure ball diameter with a calliper.", "تحقق بزيت/معيار مرجعي معلوم اللزوجة؛ قِس قطر الكرة بالقدمة."),
        Bi("Drop the ball on the axis, record; mark scale lines and the tube region in the app.", "أسقط الكرة على المحور وسجّل؛ حدد خطوط المقياس ومنطقة الأنبوب في التطبيق."),
        Bi("Air bubbles on the ball, off-axis fall, d/D too large, not yet terminal velocity.", "فقاعات على الكرة، سقوط خارج المحور، نسبة d/D كبيرة، عدم الوصول للسرعة النهائية."),
        Bi("Absolute Pa·s when Re < 0.1, d/D ≤ 0.3 and terminal velocity hold; ±3–8 % typical.", "قيمة مطلقة بوحدة Pa·s عند تحقق Re < 0.1 وd/D ≤ 0.3 والسرعة النهائية؛ ±3–8% عادة."),
        Bi("Bicycle bearing balls; tall olive jar.", "كرات رولمان دراجة؛ مرطبان زيتون طويل."),
    ) { box(0.42f, 0.05f, 0.16f, 0.9f); fill(0.43f, 0.15f, 0.14f, 0.79f, HoneyAmber); drawCircle(Color.DarkGray, 10f, Offset(0.5f * size.width, 0.45f * size.height)); ln(0.6f, 0.3f, 0.66f, 0.3f); ln(0.6f, 0.8f, 0.66f, 0.8f) },
    ToolGuide(
        Bi("Visible spectrometer", "محلل الطيف الضوئي"),
        Bi("Black box, stable white LED (or halogen), slit (two razor blades ~0.1–0.3 mm), diffraction grating (1000 lines/mm, or a DVD piece), cuvette holder (10 mm plastic cuvette), phone mount, compact fluorescent lamp for calibration.", "صندوق أسود، LED أبيض مستقر (أو هالوجين)، شق (شفرتان ~0.1–0.3 ملم)، محزوز حيود (1000 خط/ملم أو قطعة DVD)، حامل خلية (خلية بلاستيكية 10 ملم)، حامل هاتف، مصباح فلورسنت موفر للمعايرة."),
        Bi("Light → cuvette → slit → grating at ~45° in front of the lens; slit–grating distance 10–20 cm.", "الضوء ← الخلية ← الشق ← المحزوز بزاوية ~45° أمام العدسة؛ المسافة بين الشق والمحزوز 10–20 سم."),
        Bi("Paint inside black; align slit parallel to grating lines; the spectrum must appear as a horizontal band in the camera.", "اطلِ الداخل بالأسود؛ اجعل الشق موازياً لخطوط المحزوز؛ يجب أن يظهر الطيف كشريط أفقي في الكاميرا."),
        Bi("Photograph the CFL through the slit, assign Hg lines 435.8 and 546.1 nm (+ 611.6 nm Eu) to peaks → save. Record dark (light off) and reference (blank cuvette) with locked exposure.", "صوّر المصباح الفلورسنت عبر الشق، وعيّن خطوط الزئبق 435.8 و546.1 نانومتر (+611.6 للأوروبيوم) للقمم ← احفظ. سجّل الإشارة المظلمة (الضوء مطفأ) والمرجع (خلية فارغة) مع قفل التعريض."),
        Bi("Dilute honey (e.g. 1:1 w/w in water) for transmission; same cuvette orientation every time.", "خفّف العسل (مثلاً 1:1 وزناً بالماء) للنفاذية؛ نفس اتجاه الخلية كل مرة."),
        Bi("Saturation, stray light, moving the phone after calibration, LED warm-up drift.", "التشبع، الضوء الشارد، تحريك الهاتف بعد المعايرة، انحراف LED قبل الاستقرار."),
        Bi("Only 400–700 nm; resolution ~5–10 nm; relative absorbance only. No IR/UV claims.", "فقط 400–700 نانومتر؛ دقة تمييز ~5–10 نانومتر؛ امتصاص نسبي فقط. لا ادعاءات للأشعة تحت الحمراء أو فوق البنفسجية."),
        Bi("Cereal box + DVD fragment + two blades + tape.", "علبة حبوب + قطعة DVD + شفرتان + لاصق."),
    ) { box(0.05f, 0.35f, 0.9f, 0.35f); fill(0.08f, 0.45f, 0.08f, 0.15f, Color.Yellow); fill(0.25f, 0.45f, 0.06f, 0.15f, HoneyAmber); ln(0.45f, 0.38f, 0.45f, 0.67f); ln(0.65f, 0.38f, 0.72f, 0.67f); phone(0.78f, 0.25f) },
    ToolGuide(
        Bi("Microscopy platform", "منصة التصوير المجهري"),
        Bi("Clip-on macro/micro lens (×30–×100) or USB/OTG microscope, glass slides and cover slips, stage micrometer (0.01 mm divisions), LED backlight, distilled water, small centrifuge tube (optional).", "عدسة مكبرة تثبت على الهاتف (×30–×100) أو مجهر USB/OTG، شرائح زجاجية وأغطية، شريحة ميكرومتر (أقسام 0.01 ملم)، إضاءة خلفية LED، ماء مقطر، أنبوب طرد مركزي صغير (اختياري)."),
        Bi("Stage stable to < 0.1 mm; lens centred over the camera.", "منصة ثابتة بدقة أقل من 0.1 ملم؛ العدسة في مركز الكاميرا."),
        Bi("Fix the lens on the camera; place the slide on a backlit stage; focus by small spacers.", "ثبّت العدسة على الكاميرا؛ ضع الشريحة على منصة مضاءة من الخلف؛ اضبط التركيز بفواصل صغيرة."),
        Bi("Photograph the stage micrometer, mark a known length → Microscopy › Calibrate.", "صوّر شريحة الميكرومتر وحدد طولاً معلوماً ← المختبر المجهري › المعايرة."),
        Bi("Dissolve 10 g honey in 20 mL water, centrifuge or let settle, place a drop of sediment on the slide.", "أذب 10 غ عسل في 20 مل ماء، اطرد مركزياً أو اترك ليترسب، ضع قطرة من الراسب على الشريحة."),
        Bi("Wrong scale after zoom change, overlapping grains, debris counted as pollen.", "مقياس خاطئ بعد تغيير التكبير، تداخل الحبوب، احتساب الشوائب كحبوب لقاح."),
        Bi("Size ±1–2 px × scale; identification requires an expert or a validated model; ≥ 300 grains for a pollen spectrum.", "الحجم ±1–2 بكسل × المقياس؛ التعريف يحتاج خبيراً أو نموذجاً متحققاً منه؛ ≥ 300 حبة لطيف لقاح."),
        Bi("Laser-pointer lens or a water-drop lens on the camera.", "عدسة مؤشر ليزر أو عدسة قطرة ماء على الكاميرا."),
    ) { phone(0.44f, 0.1f); drawCircle(line, 18f, Offset(0.5f * size.width, 0.3f * size.height), style = Stroke(3f)); fill(0.3f, 0.6f, 0.4f, 0.04f, Color.LightGray); fill(0.3f, 0.75f, 0.4f, 0.08f, HoneyGold) },
    ToolGuide(
        Bi("Stable lighting system", "نظام الإضاءة الثابتة"),
        Bi("High-CRI LED panel (≥ 90), constant-current driver or USB power bank, diffuser, light-tight enclosure.", "لوح LED بمؤشر تجسيد لون مرتفع (≥ 90)، مشغل تيار ثابت أو بنك طاقة USB، ناشر ضوء، غلاف معتم."),
        Bi("Panel at least as large as the sample field; distance 10–20 cm.", "اللوح بحجم حقل العينة على الأقل؛ المسافة 10–20 سم."),
        Bi("Avoid PWM-dimmed LEDs (flicker bands); warm up 10 minutes before measuring.", "تجنب LED المعتم بتقنية PWM (أشرطة الوميض)؛ سخّنه 10 دقائق قبل القياس."),
        Bi("Calibration › Light: record the level; re-check before each session; verify colour chart ΔE weekly.", "مركز المعايرة › الإضاءة: سجّل المستوى؛ أعد التحقق قبل كل جلسة؛ تحقق من ΔE للوحة الألوان أسبوعياً."),
        Bi("Turn off room lights; lock exposure and white balance in the smart camera.", "أطفئ إضاءة الغرفة؛ اقفل التعريض وتوازن الأبيض في الكاميرا الذكية."),
        Bi("Flicker, battery voltage drop, ageing LEDs, mixed ambient light.", "الوميض، انخفاض جهد البطارية، تقادم الـLED، اختلاط الإضاءة المحيطة."),
        Bi("Drift of a few % per hour if not stabilised.", "انحراف بضعة % في الساعة إذا لم تستقر."),
        Bi("USB LED reading lamp + power bank.", "مصباح قراءة LED بمنفذ USB + بنك طاقة."),
    ) { fill(0.25f, 0.15f, 0.5f, 0.08f, Color.Yellow); for (i in 0..4) ln(0.3f + i * 0.1f, 0.25f, 0.3f + i * 0.1f, 0.6f, Color(0xFFFFE082)); fill(0.38f, 0.65f, 0.24f, 0.2f, HoneyAmber) },
)

@Composable
fun ToolsGuideScreen(onBack: () -> Unit) {
    val lang = AppLanguage.current()
    var open by remember { mutableStateOf<Int?>(null) }
    LabScaffold(stringResource(R.string.sec_tools), onBack) {
        for ((i, t) in toolGuides.withIndex()) SectionCard {
            Text(t.title.get(lang), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium, modifier = Modifier.fillMaxWidth().clickable { open = if (open == i) null else i })
            if (open == i) {
                Canvas(Modifier.fillMaxWidth().height(160.dp)) { t.draw(this) }
                for ((label, text) in listOf(R.string.tool_materials to t.materials, R.string.tool_dimensions to t.dimensions, R.string.tool_assembly to t.assembly,
                    R.string.tool_calibration to t.calibration, R.string.tool_usage to t.usage, R.string.tool_errors to t.errors, R.string.tool_accuracy to t.accuracy, R.string.tool_lowcost to t.lowCost)) {
                    Text(stringResource(label), fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                    Text(text.get(lang), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
