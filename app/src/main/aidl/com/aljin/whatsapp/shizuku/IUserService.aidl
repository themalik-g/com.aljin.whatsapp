package com.aljin.whatsapp.shizuku;

interface IUserService {
    void destroy() = 16777114;
    void exit() = 1;
    int getUid() = 2;
    String execShell(String command) = 3;
}
