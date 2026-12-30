/*
 * Copyright (c) 2026 dawnofwar911
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package dev.dawnofwar911.enhancedglance.energy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OctopusParseTest {
    private val now = EnergyRates.parseInstant("2026-12-30T12:00Z")!!

    // Made-up account, shaped like GET /v1/accounts/<number>/
    private val account = """
        {"number":"A-00000000","properties":[{"id":1,"electricity_meter_points":[
          {"mpan":"1000000000000","is_export":true,"meters":[{"serial_number":"X1"}],
           "agreements":[{"tariff_code":"E-1R-AGILE-OUTGOING-19-05-13-H","valid_from":"2024-01-01T00:00:00Z","valid_to":null}]},
          {"mpan":"2000000000000","is_export":false,"meters":[{"serial_number":"OLD"},{"serial_number":"21L0000000"}],
           "agreements":[
             {"tariff_code":"E-1R-VAR-22-11-01-H","valid_from":"2023-01-01T00:00:00Z","valid_to":"2025-06-01T00:00:00+01:00"},
             {"tariff_code":"E-1R-AGILE-24-10-01-H","valid_from":"2025-06-01T00:00:00+01:00","valid_to":null}]}
        ]}]}
    """.trimIndent()

    @Test fun accountTariffAndMeter() {
        val a = OctopusParse.parseAccount(account, now)
        assertEquals("AGILE-24-10-01", a.tariff?.product)
        assertEquals("H", a.tariff?.region)
        assertEquals(TariffKind.AGILE, a.tariff?.kind)
        assertEquals(OctopusParse.Meter("2000000000000", "21L0000000"), a.meter)
    }

    @Test fun classifiesProducts() {
        assertEquals(TariffKind.AGILE, OctopusParse.classify("AGILE-24-10-01"))
        assertEquals(TariffKind.TRACKER, OctopusParse.classify("SILVER-26-12-18"))
        assertEquals(TariffKind.GO, OctopusParse.classify("GO-VAR-22-10-14"))
        assertEquals(TariffKind.INTELLIGENT_GO, OctopusParse.classify("IOG-SMB-VAR-26-11-04"))
        assertEquals(TariffKind.INTELLIGENT_GO, OctopusParse.classify("INTELLI-VAR-22-10-14"))
        assertEquals(TariffKind.COSY, OctopusParse.classify("COSY-22-12-08"))
        assertEquals(TariffKind.FLEXIBLE, OctopusParse.classify("VAR-22-11-01"))
        assertEquals(TariffKind.OTHER, OctopusParse.classify("AGILE-OUTGOING-19-05-13"))
        assertEquals(TariffKind.OTHER, OctopusParse.classify("FLUX-IMPORT-23-02-14"))
        assertNull(OctopusParse.tariffFromCode("E-2R-VAR-22-11-01-H"))
    }

    // Trimmed from GET /v1/products/?brand=OCTOPUS_ENERGY&is_variable=true (30 Dec 2026)
    private val products = """
        {"count":6,"results":[
         {"code":"AGILE-24-10-01","direction":"IMPORT","display_name":"Agile Octopus","is_tracker":false,"is_prepay":false,"is_business":false,"available_from":"2024-10-01T00:00:00+01:00"},
         {"code":"AGILE-OUTGOING-19-05-13","direction":"EXPORT","display_name":"Agile Outgoing Octopus","is_tracker":false,"is_prepay":false,"is_business":false,"available_from":"2018-01-01T00:00:00Z"},
         {"code":"GO-VAR-22-10-14","direction":"IMPORT","display_name":"Octopus Go","is_tracker":false,"is_prepay":false,"is_business":false,"available_from":"2022-10-14T00:00:00+01:00"},
         {"code":"IOG-SMB-VAR-26-10-29","direction":"IMPORT","display_name":"Intelligent Octopus Go Max","is_tracker":false,"is_prepay":false,"is_business":false,"available_from":"2026-10-29T00:00:00Z"},
         {"code":"IOG-SMB-VAR-26-11-04","direction":"IMPORT","display_name":"Intelligent Octopus Go","is_tracker":false,"is_prepay":false,"is_business":false,"available_from":"2026-11-05T00:00:00Z"},
         {"code":"SILVER-26-12-18","direction":"IMPORT","display_name":"Octopus Tracker","is_tracker":true,"is_prepay":false,"is_business":false,"available_from":"2026-12-18T00:00:00Z"},
         {"code":"VAR-22-11-01","direction":"IMPORT","display_name":"Flexible Octopus","is_tracker":false,"is_prepay":false,"is_business":false,"available_from":"2023-03-28T10:35:00+01:00"}
        ]}
    """.trimIndent()

    @Test fun picksPublicProducts() {
        assertEquals("AGILE-24-10-01", OctopusParse.pickProduct(products, TariffKind.AGILE))
        assertEquals("GO-VAR-22-10-14", OctopusParse.pickProduct(products, TariffKind.GO))
        assertEquals("IOG-SMB-VAR-26-11-04", OctopusParse.pickProduct(products, TariffKind.INTELLIGENT_GO))
        assertEquals("SILVER-26-12-18", OctopusParse.pickProduct(products, TariffKind.TRACKER))
        assertEquals("VAR-22-11-01", OctopusParse.pickProduct(products, TariffKind.FLEXIBLE))
        assertNull(OctopusParse.pickProduct(products, TariffKind.COSY))
    }

    @Test fun regionFromGridSupplyPoints() {
        assertEquals("A", OctopusParse.parseRegion("""{"count":1,"next":null,"previous":null,"results":[{"group_id":"_A"}]}"""))
        assertNull(OctopusParse.parseRegion("""{"count":0,"results":[]}"""))
        assertEquals("E-1R-AGILE-24-10-01-A", OctopusParse.tariffCode("AGILE-24-10-01", "A"))
    }

    @Test fun ratesPreferDirectDebit() {
        val json = """{"results":[
          {"value_exc_vat":23.0,"value_inc_vat":24.15,"valid_from":"2026-10-01T00:00:00Z","valid_to":null,"payment_method":"DIRECT_DEBIT"},
          {"value_exc_vat":24.0,"value_inc_vat":25.2,"valid_from":"2026-10-01T00:00:00Z","valid_to":null,"payment_method":"NON_DIRECT_DEBIT"}]}"""
        val rates = OctopusParse.parseRates(json)
        assertEquals(1, rates.size)
        assertEquals(24.15, rates[0].pence, 1e-9)
        assertNull(rates[0].to)
    }

    @Test fun savingSessions() {
        val json = """{"data":{"savingSessions":{
          "events":[{"id":"1","code":"S1","startAt":"2026-12-30T17:30:00+00:00","endAt":"2026-12-30T18:30:00+00:00","eventType":"TURN_DOWN"},
                    {"id":"2","code":"S2","startAt":"2026-12-29T17:30:00+00:00","endAt":"2026-12-29T18:30:00+00:00","eventType":"TURN_DOWN"},
                    {"id":"3","code":"U1","startAt":"2026-12-31T10:00:00+00:00","endAt":"2026-12-31T11:00:00+00:00","eventType":"TURN_UP"}],
          "account":{"joinedEvents":[{"eventId":"1","startAt":"2026-12-30T17:30:00+00:00","endAt":"2026-12-30T18:30:00+00:00","eventType":"TURN_DOWN"}]}}}}"""
        val sessions = OctopusParse.parseSavingSessions(json, now)!!
        assertEquals(1, sessions.size)
        assertTrue(sessions[0].joined)
        assertNull(OctopusParse.parseSavingSessions("""{"errors":[{"message":"x"}]}""", now))
    }

    @Test fun usageSumsTheDay() {
        val json = """{"results":[
          {"consumption":0.5,"interval_start":"2026-12-30T00:00:00Z","interval_end":"2026-12-30T00:30:00Z"},
          {"consumption":0.25,"interval_start":"2026-12-30T00:30:00Z","interval_end":"2026-12-30T01:00:00Z"},
          {"consumption":9.0,"interval_start":"2026-12-29T23:30:00Z","interval_end":"2026-12-30T00:00:00Z"}]}"""
        val day = EnergyRates.parseInstant("2026-12-30T00:00Z")!!
        assertEquals(0.75, OctopusParse.usage(json, day, day + 86_400_000L)!!, 1e-9)
        assertNull(OctopusParse.usage(json, day + 86_400_000L, day + 2 * 86_400_000L))
    }
}
