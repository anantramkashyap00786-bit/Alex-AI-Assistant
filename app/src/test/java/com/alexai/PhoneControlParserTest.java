package com.alexai;

import org.junit.Test;

import java.util.Calendar;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public final class PhoneControlParserTest {

    @Test
    public void parsesExplicitAndAmbiguousTimes() {
        PhoneControlParser.TimeResult morning =
            PhoneControlParser.parseTime("alarm subah 6 baje");
        assertNotNull(morning);
        assertTrue(morning.valid);
        assertFalse(morning.ambiguous);
        assertEquals(6, morning.hour);

        PhoneControlParser.TimeResult evening =
            PhoneControlParser.parseTime("meeting at 7:30 PM");
        assertNotNull(evening);
        assertEquals(19, evening.hour);
        assertEquals(30, evening.minute);

        PhoneControlParser.TimeResult ambiguous =
            PhoneControlParser.parseTime("alarm for 7:30");
        assertNotNull(ambiguous);
        assertTrue(ambiguous.ambiguous);
        assertEquals(19, ambiguous.hourWithPeriod(true));
        assertEquals(7, ambiguous.hourWithPeriod(false));
    }

    @Test
    public void rejectsInvalidTimesAndIgnoresBareNumbers() {
        PhoneControlParser.TimeResult invalid =
            PhoneControlParser.parseTime("set alarm at 25:10");
        assertNotNull(invalid);
        assertTrue(invalid.invalid);
        assertNull(PhoneControlParser.parseTime("alarm 7"));
    }

    @Test
    public void parsesTomorrowFromAnExplicitReferenceDate() {
        Calendar now = Calendar.getInstance();
        now.clear();
        now.set(2026, Calendar.NOVEMBER, 20, 17, 0);

        Calendar tomorrow = PhoneControlParser.parseDate("meeting kal", now);
        assertNotNull(tomorrow);
        assertEquals(21, tomorrow.get(Calendar.DAY_OF_MONTH));
        assertEquals(Calendar.NOVEMBER, tomorrow.get(Calendar.MONTH));
    }

    @Test
    public void parsesNumericAndNamedCalendarDates() {
        Calendar now = Calendar.getInstance();
        now.clear();
        now.set(2026, Calendar.NOVEMBER, 20, 17, 0);

        Calendar numeric =
            PhoneControlParser.parseDate("event on 21/11/2026", now);
        assertNotNull(numeric);
        assertEquals(21, numeric.get(Calendar.DAY_OF_MONTH));
        assertEquals(Calendar.NOVEMBER, numeric.get(Calendar.MONTH));

        Calendar named =
            PhoneControlParser.parseDate("event November 24", now);
        assertNotNull(named);
        assertEquals(24, named.get(Calendar.DAY_OF_MONTH));
        assertEquals(Calendar.NOVEMBER, named.get(Calendar.MONTH));

        assertNull(PhoneControlParser.parseDate("event on 32/11/2026", now));
    }

    @Test
    public void parsesVolumePercentWithAndWithoutPercentSign() {
        assertEquals(50, PhoneControlParser.parseVolumePercentage("volume 50%"));
        assertEquals(
            35,
            PhoneControlParser.parseVolumePercentage("media volume 35 percent")
        );
        assertEquals(45, PhoneControlParser.parseVolumePercentage("set volume to 45"));
        assertEquals(-1, PhoneControlParser.parseVolumePercentage("volume 120%"));
    }

    @Test
    public void classifiesDeviceCommandsBeforeTheyCanReachAiChat() {
        assertEquals(
            PhoneControlParser.CommandKind.OPEN_APP,
            PhoneControlParser.classifyCommand("Hello Alex, open WhatsApp")
        );
        assertEquals(
            PhoneControlParser.CommandKind.INCREASE_VOLUME,
            PhoneControlParser.classifyCommand("increase volume")
        );
        assertEquals(
            PhoneControlParser.CommandKind.INCREASE_VOLUME,
            PhoneControlParser.classifyCommand("turn up the volume")
        );
        assertEquals(
            PhoneControlParser.CommandKind.SET_VOLUME,
            PhoneControlParser.classifyCommand("volume ko 40 pratishat")
        );
        assertEquals(
            PhoneControlParser.CommandKind.SET_ALARM,
            PhoneControlParser.classifyCommand("set alarm for 7:30 pm")
        );
        assertEquals(
            PhoneControlParser.CommandKind.NAVIGATE_HOME,
            PhoneControlParser.classifyCommand("take me home")
        );
        assertEquals(
            PhoneControlParser.CommandKind.SEND_SMS,
            PhoneControlParser.classifyCommand(
                "send SMS to Rahul saying I am late"
            )
        );
        assertEquals(
            PhoneControlParser.CommandKind.UNKNOWN,
            PhoneControlParser.classifyCommand("tell me a joke")
        );
        assertEquals(
            PhoneControlParser.CommandKind.BATTERY_STATUS,
            PhoneControlParser.classifyCommand("is my phone charging")
        );
        assertEquals(
            PhoneControlParser.CommandKind.OPEN_SETTINGS,
            PhoneControlParser.classifyCommand("open Settings")
        );
        assertEquals(
            PhoneControlParser.CommandKind.GO_BACK,
            PhoneControlParser.classifyCommand("go back")
        );
        assertEquals(
            PhoneControlParser.CommandKind.SEARCH_MAPS,
            PhoneControlParser.classifyCommand("search Google Maps for airport")
        );
    }

    @Test
    public void recognizesWakeWordVariantsWithoutMatchingUnrelatedSpeech() {
        assertTrue(PhoneControlParser.isAlexWakeWord("Alex"));
        assertTrue(PhoneControlParser.isAlexWakeWord("Hello Alex"));
        assertTrue(PhoneControlParser.isAlexWakeWord("Hey Alex"));
        assertFalse(PhoneControlParser.isAlexWakeWord("Alexa"));
        assertFalse(PhoneControlParser.isAlexWakeWord(null));
    }

    @Test
    public void identifiesCreatorAndOwnerQuestionsForLocalReplies() {
        assertEquals(
            PhoneControlParser.IdentityQuestion.CREATED_BY,
            PhoneControlParser.classifyIdentityQuestion("Who made you?")
        );
        assertEquals(
            PhoneControlParser.IdentityQuestion.CREATED_BY,
            PhoneControlParser.classifyIdentityQuestion("Tumhe kisne banaya?")
        );
        assertEquals(
            PhoneControlParser.IdentityQuestion.OWNER,
            PhoneControlParser.classifyIdentityQuestion("Who is your owner?")
        );
        assertEquals(
            PhoneControlParser.IdentityQuestion.OWNER,
            PhoneControlParser.classifyIdentityQuestion(
                "Tumhara malik kaun hai?"
            )
        );
        assertEquals(
            PhoneControlParser.IdentityQuestion.NONE,
            PhoneControlParser.classifyIdentityQuestion("Tell me a joke")
        );
    }

    @Test
    public void matchesCommonAppAliasesAndContactNameParts() {
        assertEquals(
            100,
            PhoneControlParser.appNameScore("you tube", "YouTube")
        );
        assertTrue(PhoneControlParser.contactNameMatches(
            "Rahul",
            "Rahul Sharma"
        ));
        assertTrue(PhoneControlParser.contactNameMatches(
            "Raju",
            "Raju"
        ));
        assertFalse(PhoneControlParser.contactNameMatches(
            "Rahul",
            "Rohan Sharma"
        ));
    }
}
