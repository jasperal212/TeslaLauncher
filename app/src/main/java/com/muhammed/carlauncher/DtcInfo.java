package com.muhammed.carlauncher;

import java.util.HashMap;
import java.util.Map;

/** Plain-language meaning and the usual fix for common OBD-II fault codes. */
class DtcInfo {

    private static final Map<String, String> M = new HashMap<String, String>();

    static {
        put("P0300", "Random misfire", "Check spark plugs and coils, then fuel filter and vacuum leaks");
        put("P0301", "Cylinder 1 misfire", "Swap/replace spark plug and ignition coil of cylinder 1");
        put("P0302", "Cylinder 2 misfire", "Swap/replace spark plug and ignition coil of cylinder 2");
        put("P0303", "Cylinder 3 misfire", "Swap/replace spark plug and ignition coil of cylinder 3");
        put("P0304", "Cylinder 4 misfire", "Swap/replace spark plug and ignition coil of cylinder 4");
        put("P0420", "Catalytic converter efficiency low", "Check the rear oxygen sensor first, then the catalytic converter");
        put("P0430", "Catalytic converter efficiency low (bank 2)", "Check rear oxygen sensor, then the catalytic converter");
        put("P0171", "Mixture too lean", "Look for vacuum/air leaks, clean the MAF sensor, check fuel pressure");
        put("P0174", "Mixture too lean (bank 2)", "Look for vacuum/air leaks, clean the MAF sensor");
        put("P0172", "Mixture too rich", "Check injectors, MAF sensor, fuel pressure regulator");
        put("P0101", "Air flow sensor out of range", "Clean or replace the MAF sensor, check the air filter and intake hose");
        put("P0113", "Intake air temperature sensor high", "Check the sensor and its connector");
        put("P0117", "Coolant temperature sensor low", "Check the coolant sensor and wiring");
        put("P0118", "Coolant temperature sensor high", "Check the coolant sensor and wiring");
        put("P0128", "Engine not reaching normal temperature", "Replace the thermostat");
        put("P0135", "Front oxygen sensor heater fault", "Replace the front oxygen (air/fuel) sensor");
        put("P0141", "Rear oxygen sensor heater fault", "Replace the rear oxygen sensor");
        put("P0325", "Knock sensor circuit", "Check the knock sensor and wiring");
        put("P0335", "Crankshaft position sensor", "Check or replace the crankshaft sensor (car may not start)");
        put("P0340", "Camshaft position sensor", "Check or replace the camshaft sensor");
        put("P0442", "EVAP small leak", "Tighten or replace the fuel cap first, then check EVAP hoses");
        put("P0455", "EVAP large leak", "Check the fuel cap is closed, then EVAP hoses and purge valve");
        put("P0456", "EVAP very small leak", "Replace the fuel cap, check EVAP hoses");
        put("P0441", "EVAP purge flow wrong", "Check the EVAP purge valve");
        put("P1456", "Honda EVAP leak (fuel tank area)", "Check the fuel cap and EVAP canister/hoses");
        put("P0505", "Idle control system", "Clean the throttle body / idle air control valve");
        put("P0506", "Idle speed lower than expected", "Clean the throttle body, check for vacuum leaks");
        put("P0507", "Idle speed higher than expected", "Check for vacuum leaks, clean the throttle body");
        put("P0700", "Transmission control system fault", "Read the transmission codes with a Honda-capable scanner");
        put("P0740", "Torque converter clutch circuit", "Check the transmission fluid level and condition");
        put("P0401", "EGR flow low", "Clean the EGR valve and passages");
        put("P0500", "Vehicle speed sensor", "Check the speed sensor and wiring");
        put("P0562", "System voltage low", "Test the battery and alternator");
        put("P0563", "System voltage high", "Test the alternator / voltage regulator");
    }

    private static void put(String code, String meaning, String fix) {
        M.put(code, meaning + ". Fix: " + fix + ".");
    }

    static String describe(String code) {
        String s = M.get(code);
        return s != null ? s : "No built-in description. Search the code on the internet or ask a mechanic.";
    }
}
