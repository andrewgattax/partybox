// Contratto MQTT: PROJECT_SPECS.md §5 (prefisso alcolbox/)
export const TOPICS = {
  nfcScan: 'alcolbox/nfc/scan',           // A1 → BE
  nfcSignup: 'alcolbox/nfc/signup',       // A1 → BE
  nfcStatus: 'alcolbox/nfc/status',       // BE → A1 (retained)
  nfcFeedback: 'alcolbox/nfc/feedback',   // BE → A1
  measureRequest: 'alcolbox/measure/request', // BE → A2
  measureResult: 'alcolbox/measure/result',   // A2 → BE
  sensorStatus: 'alcolbox/sensor/status',     // BE → A2 (retained)
  sensorFeedback: 'alcolbox/sensor/feedback', // BE → A2: esito della misura
  nfcOnline: 'alcolbox/nfc/online',           // A1 → BE (retained + Last Will)
  sensorOnline: 'alcolbox/sensor/online',     // A2 → BE (retained + Last Will)
};
