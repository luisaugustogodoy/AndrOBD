package com.fr3ts0n.ecu.prot.obd;

import com.fr3ts0n.prot.TelegramWriter;

import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Behaviour of the ELM protocol on "NO DATA" responses while reading data:
 * a single unanswered request must not restart the protocol, an ECU which
 * stays silent still has to.
 */
class ElmProtNoDataTest
{
	/**
	 * Simulate an adapter and ECU while the protocol is reading data.
	 *
	 * @param silentPids PIDs (hex, 2 digits) which the ECU never answers
	 * @param requests   number of data requests to serve
	 * @return number of times the protocol was selected (ATSP...) by the app
	 */
	private static int countProtocolSelections(Set<String> silentPids, int requests)
	{
		ElmProt elm = new ElmProt();
		final Deque<String> txQueue = new ArrayDeque<>();
		elm.addTelegramWriter(new TelegramWriter()
		{
			@Override
			public int writeTelegram(char[] buffer)
			{
				txQueue.add(new String(buffer));
				return buffer.length;
			}

			@Override
			public int writeTelegram(char[] buffer, int type, Object id)
			{
				txQueue.add(new String(buffer));
				return buffer.length;
			}
		});

		// bring protocol into "reading data" state
		elm.setService(ObdProt.OBD_SVC_DATA);
		// supported PIDs 01..20
		elm.handleTelegram("4100BE3EA813".toCharArray());
		elm.setStatus(ElmProt.STAT.CONNECTED);
		txQueue.clear();
		elm.writeTelegram(new char[0], ObdProt.OBD_SVC_DATA, elm.getNextSupportedPid());

		int selections = 0;
		int served = 0;
		boolean searching = false;
		while (!txQueue.isEmpty() && served < requests)
		{
			String tx = txQueue.poll().trim().toUpperCase();
			if (tx.startsWith("ATSP"))
			{
				selections++;
				searching = true;
			}
			if (tx.startsWith("AT"))
			{
				elm.handleTelegram("OK".toCharArray());
				elm.handleTelegram(">".toCharArray());
				continue;
			}
			String pid = tx.length() >= 4 ? tx.substring(2, 4) : "";
			served++;
			if (searching)
			{
				elm.handleTelegram("SEARCHING...".toCharArray());
				searching = false;
			}
			if (silentPids.contains(pid))
			{
				elm.handleTelegram("NODATA".toCharArray());
			} else
			{
				elm.handleTelegram(("41" + pid + "5A5A5A5A").toCharArray());
			}
			elm.handleTelegram(">".toCharArray());
		}
		return selections;
	}

	@Test
	void singleUnansweredPid_doesNotRestartProtocol()
	{
		// the ECU never answers PID 0B, but all other PIDs are fine
		int selections = countProtocolSelections(new HashSet<>(Arrays.asList("0B")), 240);
		assertEquals(0, selections);
	}

	@Test
	void silentEcu_restartsProtocol()
	{
		// the ECU does not answer any of the supported PIDs
		Set<String> all = new HashSet<>(Arrays.asList(
			"01", "03", "04", "05", "06", "07", "0B", "0C", "0D", "0E", "0F",
			"11", "12", "13", "14", "15", "17", "18", "19", "1A", "1B", "1C", "1F", "20"));
		int selections = countProtocolSelections(all, 60);
		assertTrue(selections > 0, "protocol must be selected again if ECU stays silent");
	}
}
