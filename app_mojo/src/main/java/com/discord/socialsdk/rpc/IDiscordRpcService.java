package com.discord.socialsdk.rpc;

import android.os.Binder;
import android.os.IBinder;
import android.os.IInterface;
import android.os.Parcel;
import android.os.RemoteException;

/**
 * Client-side binder stub for the Discord Android app's Rich Presence RPC
 * service. Transaction codes and parcel layout mirror Discord's published
 * Social SDK wire protocol (the same SET_ACTIVITY frames the desktop
 * discord-ipc protocol uses), so an app can publish presence without
 * bundling Discord's native SDK.
 */
public interface IDiscordRpcService extends IInterface {
    String DESCRIPTOR = "com.discord.socialsdk.rpc.IDiscordRpcService";

    IDiscordRpcConnection connect(long applicationId, String version, IDiscordRpcCallback callback)
            throws RemoteException;

    abstract class Stub extends Binder implements IDiscordRpcService {
        static final int TRANSACTION_connect = IBinder.FIRST_CALL_TRANSACTION + 0;

        public Stub() {
            attachInterface(this, DESCRIPTOR);
        }

        public static IDiscordRpcService asInterface(IBinder obj) {
            if (obj == null) return null;
            IInterface iin = obj.queryLocalInterface(DESCRIPTOR);
            if (iin instanceof IDiscordRpcService) return (IDiscordRpcService) iin;
            return new Proxy(obj);
        }

        @Override
        public IBinder asBinder() {
            return this;
        }

        @Override
        public boolean onTransact(int code, Parcel data, Parcel reply, int flags)
                throws RemoteException {
            if (code == TRANSACTION_connect) {
                data.enforceInterface(DESCRIPTOR);
                long arg0 = data.readLong();
                String arg1 = data.readString();
                IDiscordRpcCallback arg2 = IDiscordRpcCallback.Stub.asInterface(data.readStrongBinder());
                IDiscordRpcConnection result = connect(arg0, arg1, arg2);
                reply.writeNoException();
                reply.writeStrongBinder(result != null ? result.asBinder() : null);
                return true;
            } else if (code == INTERFACE_TRANSACTION) {
                reply.writeString(DESCRIPTOR);
                return true;
            }
            return super.onTransact(code, data, reply, flags);
        }

        private static class Proxy implements IDiscordRpcService {
            private final IBinder mRemote;

            Proxy(IBinder remote) {
                mRemote = remote;
            }

            @Override
            public IBinder asBinder() {
                return mRemote;
            }

            @Override
            public IDiscordRpcConnection connect(long applicationId, String version,
                                                 IDiscordRpcCallback callback) throws RemoteException {
                Parcel data = Parcel.obtain();
                Parcel reply = Parcel.obtain();
                try {
                    data.writeInterfaceToken(DESCRIPTOR);
                    data.writeLong(applicationId);
                    data.writeString(version);
                    data.writeStrongBinder(callback != null ? callback.asBinder() : null);
                    mRemote.transact(TRANSACTION_connect, data, reply, 0);
                    reply.readException();
                    return IDiscordRpcConnection.Stub.asInterface(reply.readStrongBinder());
                } finally {
                    reply.recycle();
                    data.recycle();
                }
            }
        }
    }
}
