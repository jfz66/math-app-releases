package com.jfz66.mathapp.web;

import android.os.Bundle;
import com.getcapacitor.BridgeActivity;

/** Remplace le fichier créé par « npx cap add android » : ajoute le Bluetooth du duel (essai du 31 décembre). */
public class MainActivity extends BridgeActivity {

    @Override
    public void onCreate(Bundle savedInstanceState) {
        registerPlugin(DuelBluetoothPlugin.class);
        super.onCreate(savedInstanceState);
    }
}
