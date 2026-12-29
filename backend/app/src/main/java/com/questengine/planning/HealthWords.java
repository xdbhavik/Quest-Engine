package com.questengine.planning;

import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The signs of health that keep a text private (task 2.2.10): conditions, neurodiversity, disability, self-harm,
 * addiction, diet, fitness and mental health. No list names every condition, so a text that passes is not proof.
 *
 * <p>The lists are PLACEHOLDERS. Add to them freely; removing a word needs a reason. A new word goes in {@link #STEMS}
 * only if no harmless word holds it, also when two are joined: {@code hepat} is in {@code the-path}.
 */
final class HealthWords {

    /** Found anywhere in a word. */
    private static final Set<String> STEMS = SharingRules.words("""
            abortion addict alcohol allerg alzheim anorex antibiot arthrit asthma autism autistic bipolar bodybuild
            bulimi calori cancer chemother cholest cocaine contracept dementia depress detox diabet dietar dieti
            disabilit disease epilep fertility fitness glucose health hormon hyperten illness injur insomnia insulin
            medic meditat menopaus menstr mindful nicotin nutri obese obesity opioid overdos overweight physio
            pregnan psych schizo smoking starv steroid suicid surger surgic symptom testoster therap trauma
            underweight vaccin weightl weightt wellbeing wellness workout

            alopecia amnesia aneurysm arrhythm carcino cardiac cardiov celiac chlamyd coeliac colonoscop concuss
            constipat coronavir crohn cystic diarrh eczema emphysem endometri endoscop fibromyalg fibros gastroent
            gonorr haemophil hemophil hepatit herpes hypotens immun impairment incontinen infertil inflamm influenza
            leukaem leukem lymphom malaria melanoma migrain headach miscarr neuralg neurolog neuropath oncolog osteo
            parkinson pneumon postnatal postpartum prenatal antenatal breastfe prostat psoria rheumat rosacea
            sarcoma sciatic scleros scolio syndrom syphil thrombo thyroid tinnitus tubercul chickenpox measles
            mastectom vasectom hysterectom

            asperg dyscalc dysgraph dyslex dysmorph dysphag dysphas dysphor dyspra dyston dystroph hyperactiv
            neurodiver neurotyp stammer stutter tourette

            amputat amputee blindness braille caregiv deafness hemipleg lipread paralys paralyz parapleg prosthe
            quadripleg tetrapleg wheelchair

            selfharm selfinjur selfhurt selfmutilat

            amphetamin cannabis cigar fentanyl marijuana methadone methamphet nofap opiat pornograph relaps tobacco

            bodyfat fatloss gluten intoleran ketogen lactose metaboli overeat undereat probiot superfood vegan
            vegetar

            aerobic bodyweigh burpee calisthen crossfit deadlift fitnes getfit gymnast kettlebell physique powerlift
            treadmill triathl zumba

            anhedon antisocial bereave breathwork compulsi delusion narcissis obsessive overthink panicattack
            paranoi phobi sociopath

            acupunct adderall aspirin ayurved bariatr chiropract denture dermatol geriatr homeopath sleepwalk
            codependen hospice hypno ibuprofen naturopath orthodon ozempic paediatr palliat paracetamol pediatr
            pharmac podiatr prozac ritalin semaglutid viagra wegovy xanax""");
    /** Whole words. */
    private static final Set<String> WORDS = SharingRules.words("""
            adhd aids anxiety anxious bmi blood burnout cardio clinic covid dental dentist diet diets disorder
            disorders doctor doctors dosage dose drug drugs fasting fat fats flu grief gym hiv hospital hospitals
            ivf keto kg kgs kidney lb lbs liver muscle muscles nurse nursing ocd pain painful pains pilates pill
            pills ptsd rehab sex sexual sexuality sick sickness slim slimming smoke sober sobriety tumor tumour vape
            vaping vitamin vitamins weight yoga abnehmen adelgazar afvallen bajar dieta dimagrire gesund gesundheit
            maigrir peso regime salud salute sante

            ache aches aching acne anaemia anaemic anemia anemic angina apnea apnoea asd audhd autoimmune backache
            balding baldness biceps bifida biopsies biopsy bladder bowel bpd breast carb carbs carer carers cfs
            chemo chronic cirrhosis clinical clinician clinics copd cpr cushings deaf dialysis digestion dwarfism
            earache ebola embolism emdr erectile gastric glutes gout grieving hamstring hamstrings handicapped
            heartburn hepatic hernia heroin hiit hpv ibs impaired indigestion itching kcal kidneys libido lupus lyme
            manic meth morphine mri nausea neurosis neurotic obsessed osteopath palsy paleo pcos pmdd porn puberty
            qigong quadriceps reiki seizure seizures sepsis snoring sti stis stds stomach stomachache tabata tbi
            tics toothache tremor tremors triceps ulcer ulcers uti vertigo vomiting

            abscess addison adenoma ankylosing aphasia astigmatism ataxia atrophy autopsy bedwetting botox bunion
            bunions cataract cataracts catheter cholera colic colon coma conjunctival croup cyst cysts dandruff
            defibrillator dengue diuretic diverticular dyskinesia edema oedema embryo epidural estrogen oestrogen
            fainting fibrillation fistula gallbladder gallstone gallstones gastro genital glaucoma goitre
            haemorrhoids hemorrhoids halitosis hallucinating hangovers hives hoarding huntington huntingtons
            hydrocephalus hypochondria impetigo impotence jaundice keratosis ketamine kyphosis laryngeal laxative
            laxatives legionnaires leprosy lesion lesions lipoma lymph lymphedema lymphoedema macular mammogram
            microbiome monkeypox mpox mumps myalgic myasthenia myeloma myopia narcolepsy narcoleptic nephropathy
            neurodevelopmental norovirus ovarian ovary ovaries ovulation painkiller painkillers pancreas pancreatic
            pessary pimples placenta pleurisy polio polyp polyps pulmonary rabies retinal retinopathy rickets
            ringworm rubella salmonella scabies scurvy sinus sinuses spasm spasms spasticity spleen stent stillbirth
            stillborn stoma sunburn tachycardia tampon tetanus thrush tonsils typhoid urinary urology uterus uterine
            vagina vaginal varicose veins vitiligo wart warts whiplash

            agoraphobic arteries artery arthroscopy atrial autonomic cellulite cerebellar coeliacs conjoined
            dissociation dissociative dysautonomia echolalia encopresis enuresis fasciitis fibroid fibroids floaters
            guillain hashimotos hypermobile hypermobility kleptomania ligament ligaments mutism myopathy narcotic
            narcotics neurodisability orthotic orthotics orthopaedic orthopedic perimenopausal pyromania raynaud
            raynauds sedative sedatives sjogrens stims stimming strabismus tendinopathy tendon tendons thalassaemia
            thalassemia tourniquet trichotillomania urine valium varicocele vegetative ventricular vestibular
            zoloft""");
    /** Ordinary words in a plan about something else, but a sign of health as a goal. */
    private static final Set<String> TOPIC_WORDS = SharingRules.words("""
            abs birth breathing cure curing cycling diagnose diagnosis eat eating exercise exercises exercising
            flexibility heal healing heart jogging kilo kilos lose losing marathon meal meals mental mentally
            patient patients plank posture pounds protein pullup pullups pushup pushups recovery run runner running
            skinny sleep sleeping squat squats stamina strength stress stretches stretching stroke supplement
            supplements swim swimming thin thinner treatment virus weights

            5k 10k abuse abusive als anger angry appetite athlete athletic athletics attacks belly binge bingeing
            binging blind bloating bodies body braces caffeine cbt cerebral cope coping cough counseling counselling
            counselor counsellor cramps craving cravings crunches cutting death diagnosed disabled drink drinker
            drinking drunk dying emotional endurance exhausted exhaustion eyesight fatigue fatigued feeling feelings
            fever fit fitter flashbacks fracture fractures gamble gambler gambling handicap hangover harm harming
            hearing herbal hurt hurting infection infections ironman jog kickboxing knee knees lonely loneliness
            lunges massage mobility mood moods mourning nervous nightmares overcome overcoming panic panicking
            planks pms prescription prescriptions reflux remedies remedy reps sad sadness scars shingles shy shyness
            skincare slimmer sore spinal spine sprain stressed sugar tired toned toning transplant tummy vision
            voices waist walking withdrawal

            ankle ankles brain carpal cognitive ear ears elbow eye eyes feet hair hip hips legs lung lungs nail
            nails neck nerve nerves sensory shoulder shoulders skin somatic teeth tooth wrist wrists bone bones
            chest cleanse cleansing glute poisoning splints worry worries worrying""");
    /** Matched against the words of a text with one space between them, whatever stood there. */
    private static final Pattern PHRASES = Pattern.compile("\\b(?:"
            + "self (?:harm|injur|hurt|mutilat|cutting|care\\b|esteem|worth\\b|loathing|hatred)\\w*"
            + "|(?:kill|hurt|harm|cut|cutting|killing|hurting|harming) (?:your|one|them)sel\\w+"
            + "|(?:want|wanting|wish) to die|end (?:it all|your life)"
            + "|panic (?:attack|disorder)s?|anger management|nervous breakdown|intrusive thoughts?|mood swings?"
            + "|burn(?:ed|t)? out|feel(?:ing)? (?:low|sad|depressed|hopeless|suicidal)"
            + "|attention deficit|on the spectrum|special needs|learning (?:difficult|differenc)\\w+"
            + "|(?:hearing|sight|vision|hair|memory|fat) loss|hearing aids?|low vision|sign language"
            + "|(?:visually|hearing) impaired|disabled (?:people|person|child|children|adults?)"
            + "|(?:stop|stopping|quit|quitting|give up|giving up|cut down on|cutting down on|binge|heavy|problem) "
            + "(?:the )?(?:drink|booze|gambl|bett|weed|pot\\b|sugar|caffeine|junk food|porn|vap|smok)\\w*"
            + "|substance (?:ab)?use|twelve steps?"
            + "|(?:low|no|zero|blood) sugar|sugar free|(?:count|counting|track|tracking) macros|junk food"
            + "|(?:get|getting|keep|keeping|stay|staying|be|become|becoming) (?:fit|fitter|lean|ripped|shredded|toned)"
            + "|(?:in|into) (?:good |great |better )?shape|six pack|bulk(?:ing)? up|bench press"
            + "|personal trainer|spin(?:ning)? class(?:es)?"
            + "|tai chi|first aid|skin care|sickle cell|broken (?:arm|leg|bone|wrist|ankle|rib|toe|finger|heart)s?"
            + "|acid reflux|slipped dis[ck]|heart attacks?|high blood"
            + ")\\b");
    /** As a goal only: in a plan these are ordinary words. */
    private static final Pattern TOPIC_PHRASES = Pattern.compile("\\b(?:"
            + "(?:living|live|struggling|suffering|deal|dealing) (?:with|from)"
            + "|(?:push|pull|sit|press|chin|tone|bulk) ups?"
            + "|(?:get|stay|staying|keep|be|being) (?:more )?active|steps (?:a|per) day|\\d+ steps"
            + "|calm down|feel(?:ing)? better|look better naked"
            + ")\\b");

    private HealthWords() {
    }

    /** @param topic whether this is what a user wants to learn, rather than a text of a plan */
    static boolean isHealth(String word, boolean topic) {
        return WORDS.contains(word) || topic && TOPIC_WORDS.contains(word)
                // Any inflammation, such as tendonitis. Not a stem, because of "British".
                || word.endsWith("itis")
                || STEMS.stream().anyMatch(word::contains);
    }

    /** For signs of more than one word, such as {@code self-harm}. */
    static boolean isHealth(List<String> words, boolean topic) {
        String text = String.join(" ", words);
        return PHRASES.matcher(text).find() || topic && TOPIC_PHRASES.matcher(text).find();
    }
}
