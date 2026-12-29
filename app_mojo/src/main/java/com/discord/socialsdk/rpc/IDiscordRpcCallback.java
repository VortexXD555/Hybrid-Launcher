package com.discord.socialsdk.rpc;

import android.os.Binder;
import android.os.IBinder;
import android.os.IInterface;
import android.os.Parcel;
import android.os.RemoteException;

/**
 * Callback binder handed to Discord's Rich Presence service; Discord calls
 * these when frames arrive or the connection closes (see
 * {@link IDiscordRpcService}).
 */
public interface IDiscordRpcCallback extends IInterface {
    String DESCRIPTOR = "com.discord.socialsdk.rpc.IDiscordRpcCallback";

    void onFrame(String frame) throws RemoteException;
    void onClose(int code, String message) throws RemoteException;

    abstract class Stub extends Binder implements IDiscordRpcCallback {
        static final int TRANSACTION_onFrame = IBinder.FIRST_CALL_TRANSACTION + 0;
        static final int TRANSACTION_onClose = IBinder.FIRST_CALL_TRANSACTION + 1;

        public Stub() {
            attachInterface(this, DESCRIPTOR);
        }

        public static IDiscordRpcCallback asInterface(IBinder obj) {
            if (obj == null) return null;
            IInterface iin = obj.queryLocalInterface(DESCRIPTOR);
            if (iin instanceof IDiscordRpcCallback) return (IDiscordRpcCallback) iin;
            return new Proxy(obj);
        }

        @Override
        public IBinder asBinder() {
            return this;
        }

        @Override
        public boolean onTransact(int code, Parcel data, Parcel reply, int flags)
                throws RemoteException {
            if (code == TRANSACTION_onFrame) {
                data.enforceInterface(DESCRIPTOR);
                onFrame(data.readString());
                reply.writeNoException();
                return true;
            } else if (code == TRANSACTION_onClose) {
                data.enforceInterface(DESCRIPTOR);
                int arg0 = data.readInt();
                String arg1 = data.readString();
                onClose(arg0, arg1);
                reply.writeNoException();
                return true;
            } else if (code == INTERFACE_TRANSACTION) {
                reply.writeString(DESCRIPTOR);
                return true;
            }
            return super.onTransact(code, data, reply, flags);
        }

        private static class Proxy implements IDiscordRpcCallback {
            private final IBinder mRemote;

            Proxy(IBinder remote) {
                mRemote = remote;
            }

            @Override
            public IBinder asBinder() {
                return mRemote;
            }

            @Override
            public void onFrame(String frame) throws RemoteException {
                Parcel data = Parcel.obtain();
                Parcel reply = Parcel.obtain();
                try {
                    data.writeInterfaceToken(DESCRIPTOR);
                    data.writeString(frame);
                    mRemote.transact(TRANSACTION_onFrame, data, reply, 0);
                    reply.readException();
                } finally {
                    reply.recycle();
                    data.recycle();
                }
            }

            @Override
            public void onClose(int code, String message) throws RemoteException {
                Parcel data = Parcel.obtain();
                Parcel reply = Parcel.obtain();
                try {
                    data.writeInterfaceToken(DESCRIPTOR);
                    data.writeInt(code);
                    data.writeString(message);
                    mRemote.transact(TRANSACTION_onClose, data, reply, 0);
                    reply.readException();
                } finally {
                    reply.recycle();
                    data.recycle();
                }
            }
        }
    }
}
