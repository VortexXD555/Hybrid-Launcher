package com.discord.socialsdk.rpc;

import android.os.Binder;
import android.os.IBinder;
import android.os.IInterface;
import android.os.Parcel;
import android.os.RemoteException;

/**
 * Client-side binder stub for one Discord Rich Presence connection
 * (see {@link IDiscordRpcService}).
 */
public interface IDiscordRpcConnection extends IInterface {
    String DESCRIPTOR = "com.discord.socialsdk.rpc.IDiscordRpcConnection";

    void sendFrame(String frame) throws RemoteException;
    void disconnect() throws RemoteException;

    abstract class Stub extends Binder implements IDiscordRpcConnection {
        static final int TRANSACTION_sendFrame = IBinder.FIRST_CALL_TRANSACTION + 0;
        static final int TRANSACTION_disconnect = IBinder.FIRST_CALL_TRANSACTION + 1;

        public Stub() {
            attachInterface(this, DESCRIPTOR);
        }

        public static IDiscordRpcConnection asInterface(IBinder obj) {
            if (obj == null) return null;
            IInterface iin = obj.queryLocalInterface(DESCRIPTOR);
            if (iin instanceof IDiscordRpcConnection) return (IDiscordRpcConnection) iin;
            return new Proxy(obj);
        }

        @Override
        public IBinder asBinder() {
            return this;
        }

        @Override
        public boolean onTransact(int code, Parcel data, Parcel reply, int flags)
                throws RemoteException {
            if (code == TRANSACTION_sendFrame) {
                data.enforceInterface(DESCRIPTOR);
                sendFrame(data.readString());
                reply.writeNoException();
                return true;
            } else if (code == TRANSACTION_disconnect) {
                data.enforceInterface(DESCRIPTOR);
                disconnect();
                reply.writeNoException();
                return true;
            } else if (code == INTERFACE_TRANSACTION) {
                reply.writeString(DESCRIPTOR);
                return true;
            }
            return super.onTransact(code, data, reply, flags);
        }

        private static class Proxy implements IDiscordRpcConnection {
            private final IBinder mRemote;

            Proxy(IBinder remote) {
                mRemote = remote;
            }

            @Override
            public IBinder asBinder() {
                return mRemote;
            }

            @Override
            public void sendFrame(String frame) throws RemoteException {
                Parcel data = Parcel.obtain();
                Parcel reply = Parcel.obtain();
                try {
                    data.writeInterfaceToken(DESCRIPTOR);
                    data.writeString(frame);
                    mRemote.transact(TRANSACTION_sendFrame, data, reply, 0);
                    reply.readException();
                } finally {
                    reply.recycle();
                    data.recycle();
                }
            }

            @Override
            public void disconnect() throws RemoteException {
                Parcel data = Parcel.obtain();
                Parcel reply = Parcel.obtain();
                try {
                    data.writeInterfaceToken(DESCRIPTOR);
                    mRemote.transact(TRANSACTION_disconnect, data, reply, 0);
                    reply.readException();
                } finally {
                    reply.recycle();
                    data.recycle();
                }
            }
        }
    }
}
