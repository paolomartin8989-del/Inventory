import { NativeModules } from 'react-native';
import RFIDWithUHFBaseModule, {
  EPC_SIZE_PC_VALUE_MAP,
} from './RFIDWithUHFBaseModule';

import crypto from 'crypto-browserify';

const { RFIDWithUHFUARTModule: NativeRFIDWithUHFUARTModule } = NativeModules;

const RFIDWithUHFUARTModule = {
  ...RFIDWithUHFBaseModule,
  NativeModule: NativeRFIDWithUHFUARTModule,
  isPowerOn(): Promise<boolean> {
    return this.NativeModule.isPowerOn();
  },
  // SEUIC build: write the EPC only. No password or lock on the built-in reader.
  writeEpcAndLock: async function (
    epc: string,
    _newAccessPassword: string,
    {
      power,
      oldAccessPassword = '00000000',
      reportStatus,
      filter,
      soundEnabled = true,
    }: Parameters<typeof RFIDWithUHFBaseModule.writeEpcAndLock>[2],
  ) {
    const words = Math.ceil(epc.length / 4);
    try {
      reportStatus && reportStatus('Writing data...');
      await RFIDWithUHFUARTModule.write({
        memoryBank: 'EPC',
        accessPassword: oldAccessPassword,
        offset: 1,
        count: words + 1,
        data: EPC_SIZE_PC_VALUE_MAP[words] + epc,
        power,
        filter,
        soundEnabled: false,
      });
    } catch (e) {
      reportStatus && reportStatus('Failed on writing data');
      if (soundEnabled) RFIDWithUHFUARTModule.playSound('error');
      throw e;
    }
    reportStatus && reportStatus('Done (not locked)');
    if (soundEnabled) RFIDWithUHFUARTModule.playSound('success');
  },
  resetEpcAndUnlock: async function (
    _oldAccessPassword: string,
    {
      power,
      reportStatus,
      filter,
      soundEnabled = true,
    }: Parameters<typeof RFIDWithUHFBaseModule.resetEpcAndUnlock>[1],
  ) {
    try {
      reportStatus && reportStatus('Resetting data...');
      await RFIDWithUHFUARTModule.write({
        memoryBank: 'EPC',
        offset: 1,
        count: 4,
        data: '08000000' + crypto.randomBytes(4).toString('hex'),
        power,
        filter,
        soundEnabled: false,
      });
    } catch (e) {
      reportStatus && reportStatus('Failed while resetting data');
      if (soundEnabled) RFIDWithUHFUARTModule.playSound('error');
      throw e;
    }
    reportStatus && reportStatus('Done');
    if (soundEnabled) RFIDWithUHFUARTModule.playSound('success');
  },
};

export default RFIDWithUHFUARTModule;
