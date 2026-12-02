package com.fr3ts0n.ecu.prot.obd;

import com.fr3ts0n.ecu.EcuDataPv;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Misfire counts per cylinder from the on-board monitoring results (Mode 06, MID A2..A5)
 */
class MisfireMode06Test
{
	private ElmProt elm;

	@BeforeEach
	void setUp()
	{
		elm = new ElmProt();
		elm.reset();
		ObdProt.misfireCylinders = 4;
		ObdProt.misfireWanted = true;
		elm.setService(ObdProt.OBD_SVC_DATA);
	}

	@AfterEach
	void tearDown()
	{
		ObdProt.misfireWanted = false;
		elm.reset();
	}

	private static int count(String key)
	{
		EcuDataPv pv = (EcuDataPv) ObdProt.MisfirePvs.get(key);
		assertNotNull(pv, key);
		return ((Number) pv.get(EcuDataPv.FID_VALUE)).intValue();
	}

	@Test
	void firstAsksWhichCylindersHaveATest()
	{
		assertEquals(ObdProt.MID_SUPPORTED_A1_C0, ObdProt.nextMisfireMid(1000));
		assertEquals(ObdProt.MisfireSupport.UNKNOWN, ObdProt.getMisfireSupport());
	}

	@Test
	void supportedCylindersAreAskedInTurn()
	{
		// A1..A5 supported (general + 4 cylinders)
		elm.handleTelegram("46A0F8000000".toCharArray());
		assertEquals(ObdProt.MisfireSupport.SUPPORTED, ObdProt.getMisfireSupport());
		long t = 10_000;
		assertEquals(0xA2, ObdProt.nextMisfireMid(t));
		assertEquals(-1, ObdProt.nextMisfireMid(t + 1), "not due yet");
		t += ObdProt.MISFIRE_REQUEST_MS;
		assertEquals(0xA3, ObdProt.nextMisfireMid(t));
		t += ObdProt.MISFIRE_REQUEST_MS;
		assertEquals(0xA4, ObdProt.nextMisfireMid(t));
		t += ObdProt.MISFIRE_REQUEST_MS;
		assertEquals(0xA5, ObdProt.nextMisfireMid(t));
		t += ObdProt.MISFIRE_REQUEST_MS;
		assertEquals(0xA2, ObdProt.nextMisfireMid(t), "starts over");
	}

	@Test
	void countsOfACylinderAreRead()
	{
		// cylinder 3: average of 10 drives 4, this drive 18
		elm.handleTelegram("46A40B2400040000FFFFA40C2400120000FFFF".toCharArray());
		assertEquals(18, count("misfire_cyl3_current"));
		assertEquals(4, count("misfire_cyl3_avg10"));
	}

	@Test
	void countsOfAMultiFrameAnswerAreRead()
	{
		// the same answer as the ELM327 shows it on CAN: length, then numbered frames
		elm.handleTelegram("013".toCharArray());
		elm.handleTelegram("0:46A20B240002".toCharArray());
		elm.handleTelegram("1:0000FFFFA20C24".toCharArray());
		elm.handleTelegram("2:00070000FFFF".toCharArray());
		assertEquals(7, count("misfire_cyl1_current"));
		assertEquals(2, count("misfire_cyl1_avg10"));
	}

	@Test
	void noAnswerMeansNotSupportedAndTheDataGoesOn()
	{
		assertEquals(ObdProt.MID_SUPPORTED_A1_C0, ObdProt.nextMisfireMid(1000));
		// negative response "sub function not supported" to 06 A0
		ObdProt.lastTxMsg = "06A0";
		elm.handleTelegram("7F0612".toCharArray());
		assertEquals(ObdProt.MisfireSupport.NOT_SUPPORTED, ObdProt.getMisfireSupport());
		assertEquals(ObdProt.OBD_SVC_DATA, elm.getService(), "live data must go on");
		assertEquals(-1, ObdProt.nextMisfireMid(100_000), "not asked again");
	}

	@Test
	void demoAnswersLikeAVehicle()
	{
		DemoVehicle demo = new DemoVehicle();
		elm.handleTelegram(demo.getMisfireResponse(0xA0, 0).toCharArray());
		assertEquals(ObdProt.MisfireSupport.SUPPORTED, ObdProt.getMisfireSupport());
		elm.handleTelegram(demo.getMisfireResponse(0xA4, 100_000).toCharArray());
		assertEquals(5, count("misfire_cyl3_current"));
	}
}
