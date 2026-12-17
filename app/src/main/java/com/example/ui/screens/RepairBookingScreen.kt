package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeliveryDining
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.admin.model.ShopSettings
import com.example.model.MockData
import com.example.model.RepairBooking
import com.example.model.RepairService
import com.example.ui.components.formatInr
import androidx.compose.foundation.BorderStroke
import com.example.ui.theme.BlackBackground
import com.example.ui.theme.BlackBorder
import com.example.ui.theme.BlackSurface
import com.example.ui.theme.BlackSurfaceSecondary
import com.example.ui.theme.GoldHighlight
import com.example.ui.theme.LightBlueAccentOnDark
import com.example.ui.theme.LightBlueBg
import com.example.ui.theme.LightBlueText
import com.example.ui.theme.LightGreenText
import com.example.ui.theme.LightTextPrimary
import com.example.ui.theme.LightTextSecondary
import com.example.ui.theme.ShopPrimaryBlue
import com.example.ui.theme.ShopSuccessGreen
import com.example.ui.theme.TextMain
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.darkOutlinedTextFieldColors

@Composable
fun RepairBookingScreen(
    initialProblem: String,
    initialBrand: String,
    defaultName: String,
    defaultPhone: String,
    defaultAddress: String,
    shopInfo: ShopSettings = ShopSettings(),
    repairServices: List<RepairService> = MockData.repairServices,
    activeBookings: List<RepairBooking>,
    lastConfirmedBooking: RepairBooking?,
    isCustomerAuthenticated: Boolean = true,
    isSubmitting: Boolean = false,
    onSubmitBooking: (
        customerName: String,
        mobileNumber: String,
        brand: String,
        model: String,
        problem: String,
        pickupRequired: Boolean,
        address: String,
        preferredDate: String,
        additionalDetails: String
    ) -> Unit,
    onDismissConfirmDialog: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onSubmitWithPhotos: ((String, String, String, String, String, Boolean, String, String, String, List<android.net.Uri>) -> Unit)? = null
) {
    var photos by remember { mutableStateOf<List<android.net.Uri>>(emptyList()) }
    val photoPicker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.GetMultipleContents()
    ) { uris -> photos = (photos + uris).distinct().take(4) }
    var customerName by remember { mutableStateOf(defaultName) }
    var mobileNumber by remember { mutableStateOf(defaultPhone) }
    var selectedBrand by remember { mutableStateOf(initialBrand) }
    var modelName by remember { mutableStateOf("") }
    var selectedProblem by remember(initialProblem) { mutableStateOf(initialProblem) }
    var pickupRequired by remember { mutableStateOf(true) }
    var address by remember { mutableStateOf(defaultAddress) }
    var preferredDate by remember { mutableStateOf("Today / Earliest Slot") }
    var additionalDetails by remember { mutableStateOf("") }

    var nameError by remember { mutableStateOf(false) }
    var phoneError by remember { mutableStateOf(false) }
    var modelError by remember { mutableStateOf(false) }

    LaunchedEffect(lastConfirmedBooking) {
        if (lastConfirmedBooking != null) {
            modelName = ""
            additionalDetails = ""
            photos = emptyList()
        }
    }

    LaunchedEffect(repairServices) {
        if (selectedProblem.isBlank() && repairServices.isNotEmpty()) {
            selectedProblem = repairServices.first().title
        }
    }

    val problemOptions: List<String> = remember(repairServices) {
        repairServices.map { it.title }
    }

    val matchedSelectedService = remember(selectedProblem, repairServices) {
        repairServices.find { svc ->
            svc.title.equals(selectedProblem, ignoreCase = true) ||
                svc.title.contains(selectedProblem, ignoreCase = true) ||
                selectedProblem.contains(svc.title.substringBefore(" &").trim(), ignoreCase = true)
        }
    }

    val dateSlots = listOf(
        "Today / Earliest Slot",
        "Tomorrow Morning",
        "Tomorrow Evening",
        "Weekend Slot"
    )

    val trackedBookings = if (isCustomerAuthenticated) activeBookings.distinctBy { it.bookingId }.sortedByDescending { it.bookingTimestamp } else emptyList()

    // Confirmation Dialog
    if (lastConfirmedBooking != null) {
        AlertDialog(
            onDismissRequest = onDismissConfirmDialog,
            containerColor = Color.White,
            title = {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                    Box(
                        modifier = Modifier
                            .size(54.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFDCFCE7)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = "Success",
                            tint = ShopSuccessGreen,
                            modifier = Modifier.size(34.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Your repair request has been submitted successfully.",
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp,
                        color = LightTextPrimary,
                        textAlign = TextAlign.Center
                    )
                }
            },
            text = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Surface(
                        color = LightBlueBg,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = "Repair ID: ${lastConfirmedBooking.bookingId}",
                                fontWeight = FontWeight.Black,
                                color = LightBlueText,
                                fontSize = 16.sp
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Device: ${lastConfirmedBooking.brand} ${lastConfirmedBooking.model}",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = LightTextPrimary
                            )
                            Text(
                                text = "Issue: ${lastConfirmedBooking.problem}",
                                fontSize = 12.sp,
                                color = LightTextSecondary
                            )
                            Text(
                                text = "Status: ${lastConfirmedBooking.status}",
                                fontSize = 12.sp,
                                color = LightGreenText,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Text(
                        text = if (lastConfirmedBooking.pickupRequired) {
                            "Our technician will visit ${lastConfirmedBooking.address} for doorstep collection. Estimated repair time: 45-60 mins."
                        } else {
                            "Please bring your device to ${shopInfo.shopName}, ${shopInfo.fullAddressWithPincode}. Your slot has been reserved!"
                        },
                        fontSize = 12.sp,
                        color = LightTextSecondary,
                        lineHeight = 17.sp
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    Text(
                        text = "Need urgent help? Call ${shopInfo.shopName}: ${shopInfo.phoneNumber}",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = LightBlueText
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = onDismissConfirmDialog,
                    colors = ButtonDefaults.buttonColors(containerColor = ShopPrimaryBlue, contentColor = Color.White),
                    modifier = Modifier.fillMaxWidth().testTag("repair_dialog_ok_btn")
                ) {
                    Text("Got It, Track My Repair", fontWeight = FontWeight.Bold, color = Color.White)
                }
            }
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(com.example.ui.theme.BlackBackground)
            .testTag("repair_booking_screen")
    ) {
        // Top Bar
        Surface(
            color = com.example.ui.theme.BlackSurface,
            border = androidx.compose.foundation.BorderStroke(1.dp, com.example.ui.theme.BlackBorder),
            shadowElevation = 2.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = TextMain
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                Column {
                    Text(
                        text = "Mobile Repair Booking",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextMain
                    )
                    Text(
                        text = "SK Mobile Shoppy and Electronics Service Center • Udgir",
                        fontSize = 11.sp,
                        color = TextSecondary
                    )
                }
            }
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(16.dp)
        ) {
            // Customer Contact Info
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = BlackSurface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                    border = BorderStroke(1.dp, BlackBorder)
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text(
                            text = "Customer Information",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextMain
                        )

                        Spacer(modifier = Modifier.height(12.dp))

                        OutlinedTextField(
                            value = customerName,
                            onValueChange = {
                                customerName = it
                                nameError = it.isBlank()
                            },
                            label = { Text("Your Name *") },
                            isError = nameError,
                            colors = darkOutlinedTextFieldColors(),
                            modifier = Modifier.fillMaxWidth().testTag("repair_customer_name"),
                            singleLine = true
                        )

                        Spacer(modifier = Modifier.height(6.dp))

                        OutlinedTextField(
                            value = mobileNumber,
                            onValueChange = {
                                mobileNumber = it
                                phoneError = it.isBlank()
                            },
                            label = { Text("Mobile Number *") },
                            isError = phoneError,
                            colors = darkOutlinedTextFieldColors(),
                            modifier = Modifier.fillMaxWidth().testTag("repair_mobile_number"),
                            singleLine = true
                        )
                    }
                }
            }

            // Device Details
            item {
                Spacer(modifier = Modifier.height(8.dp))
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = BlackSurface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                    border = BorderStroke(1.dp, BlackBorder)
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text(
                            text = "Device Information",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextMain
                        )

                        Spacer(modifier = Modifier.height(6.dp))

                        Text(
                            text = "Select Mobile Brand:",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = TextSecondary
                        )

                        Spacer(modifier = Modifier.height(6.dp))

                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(MockData.popularBrands) { brand ->
                                val isSelected = brand.equals(selectedBrand, ignoreCase = true)
                                FilterChip(
                                    selected = isSelected,
                                    onClick = { selectedBrand = brand },
                                    label = { Text(brand, fontSize = 12.sp) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = ShopPrimaryBlue,
                                        selectedLabelColor = Color.White,
                                        containerColor = BlackSurfaceSecondary,
                                        labelColor = TextMain
                                    ),
                                    border = FilterChipDefaults.filterChipBorder(
                                        enabled = true,
                                        selected = isSelected,
                                        borderColor = BlackBorder,
                                        selectedBorderColor = ShopPrimaryBlue
                                    )
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(6.dp))

                        OutlinedTextField(
                            value = modelName,
                            onValueChange = {
                                modelName = it
                                modelError = it.isBlank()
                            },
                            label = { Text("Mobile Model *") },
                            placeholder = { Text("e.g. Redmi Note 12 Pro") },
                            isError = modelError,
                            colors = darkOutlinedTextFieldColors(),
                            modifier = Modifier.fillMaxWidth().testTag("repair_model_name"),
                            singleLine = true
                        )
                    }
                }
            }

            // Repair Issue Selection
            item {
                Spacer(modifier = Modifier.height(8.dp))
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = BlackSurface),
                    border = BorderStroke(1.dp, BlackBorder),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text(
                            text = "Select Problem / Fault",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextMain
                        )

                        Spacer(modifier = Modifier.height(6.dp))

                        if (problemOptions.isEmpty()) {
                            Text(
                                text = "Describe your device fault in the details box below.",
                                fontSize = 12.sp,
                                color = TextSecondary
                            )
                        } else {
                            val chunkedProblems = problemOptions.chunked(2)
                            chunkedProblems.forEach { row ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    row.forEach { problem ->
                                        val isSelected = selectedProblem.equals(problem, ignoreCase = true) ||
                                            (selectedProblem.isNotBlank() && problem.contains(selectedProblem, ignoreCase = true))
                                        Surface(
                                            modifier = Modifier
                                                .weight(1f)
                                                .padding(vertical = 4.dp)
                                                .clickable { selectedProblem = problem },
                                            shape = RoundedCornerShape(8.dp),
                                            color = if (isSelected) BlackSurfaceSecondary else BlackBackground,
                                            border = BorderStroke(
                                                width = if (isSelected) 1.5.dp else 1.dp,
                                                color = if (isSelected) ShopPrimaryBlue else BlackBorder
                                            )
                                        ) {
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                modifier = Modifier.padding(vertical = 8.dp, horizontal = 6.dp)
                                            ) {
                                                Text(
                                                    text = problem,
                                                    fontSize = 12.sp,
                                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                                    color = if (isSelected) GoldHighlight else TextMain,
                                                    textAlign = TextAlign.Center
                                                )
                                            }
                                        }
                                    }
                                    if (row.size == 1) {
                                        Spacer(modifier = Modifier.weight(1f))
                                    }
                                }
                            }
                        }

                        Text(
                            "Repair estimate will be provided after the store checks your device model and fault.",
                            fontSize = 12.sp, color = TextSecondary,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                        if (matchedSelectedService != null) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Surface(
                                color = BlackSurfaceSecondary,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, BlackBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = matchedSelectedService.title,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = TextMain
                                        )
                                        Text(
                                            text = "Turnaround: ${matchedSelectedService.turnaroundTime}",
                                            fontSize = 11.sp,
                                            color = TextSecondary
                                        )
                                    }

                                }
                            }
                        }
                    }
                }
            }

            // Pickup & Address Options
            item {
                Spacer(modifier = Modifier.height(8.dp))
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = com.example.ui.theme.BlackSurface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, com.example.ui.theme.BlackBorder)
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text(
                            text = "Pickup & Drop Service",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextMain
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { pickupRequired = true }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = pickupRequired,
                                onClick = { pickupRequired = true },
                                colors = RadioButtonDefaults.colors(
                                    selectedColor = LightBlueAccentOnDark,
                                    unselectedColor = TextSecondary
                                )
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Column {
                                Text(
                                    text = "Yes, Home Pickup in Udgir (Free)",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextMain
                                )
                                Text(
                                    text = "Executive visits your location to collect and return device",
                                    fontSize = 11.sp,
                                    color = TextSecondary
                                )
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { pickupRequired = false }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = !pickupRequired,
                                onClick = { pickupRequired = false },
                                colors = RadioButtonDefaults.colors(
                                    selectedColor = LightBlueAccentOnDark,
                                    unselectedColor = TextSecondary
                                )
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Column {
                                Text(
                                    text = "No, I will visit ${shopInfo.shopName}",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextMain
                                )
                                Text(
                                    text = "${shopInfo.fullAddressWithPincode} • ${shopInfo.formattedHours}",
                                    fontSize = 11.sp,
                                    color = TextSecondary
                                )
                            }
                        }

                        if (pickupRequired) {
                            Spacer(modifier = Modifier.height(6.dp))
                            OutlinedTextField(
                                value = address,
                                onValueChange = { address = it },
                                label = { Text("Pickup Address in Udgir *") },
                                placeholder = { Text("House/Shop No., Street, Landmark...") },
                                colors = darkOutlinedTextFieldColors(),
                                modifier = Modifier.fillMaxWidth().testTag("repair_address_input"),
                                minLines = 2
                            )
                        }

                        Spacer(modifier = Modifier.height(6.dp))

                        Text(
                            text = "Preferred Date & Time:",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = TextSecondary
                        )

                        Spacer(modifier = Modifier.height(6.dp))

                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(dateSlots) { slot ->
                                val isSelected = preferredDate == slot
                                FilterChip(
                                    selected = isSelected,
                                    onClick = { preferredDate = slot },
                                    label = { Text(slot, fontSize = 11.sp) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = ShopPrimaryBlue,
                                        selectedLabelColor = Color.White,
                                        containerColor = BlackSurfaceSecondary,
                                        labelColor = TextMain
                                    ),
                                    border = FilterChipDefaults.filterChipBorder(
                                        enabled = true,
                                        selected = isSelected,
                                        borderColor = BlackBorder,
                                        selectedBorderColor = ShopPrimaryBlue
                                    )
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(6.dp))

                        OutlinedTextField(
                            value = additionalDetails,
                            onValueChange = { additionalDetails = it },
                            label = { Text("Problem Description (Optional)") },
                            placeholder = { Text("e.g. Phone fell in water, display flickering, touch delay...") },
                            colors = darkOutlinedTextFieldColors(),
                            modifier = Modifier.fillMaxWidth().testTag("repair_notes_input"),
                            minLines = 2
                        )
                    }
                }
            }

            if (onSubmitWithPhotos != null && isCustomerAuthenticated) {
                item {
                    Text("Device Photos (Optional, 1–4)", color = GoldHighlight, fontWeight = FontWeight.Bold)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(photos) { uri ->
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                coil.compose.AsyncImage(model = uri, contentDescription = "Device photo", modifier = Modifier.size(76.dp))
                                androidx.compose.material3.TextButton(onClick = { photos = photos - uri }, enabled = !isSubmitting) { Text("Remove", color = GoldHighlight) }
                            }
                        }
                    }
                    androidx.compose.material3.OutlinedButton(onClick = { photoPicker.launch("image/*") }, enabled = photos.size < 4 && !isSubmitting) {
                        Text("Add Photos (${photos.size}/4)", color = GoldHighlight)
                    }
                }
            }

            // Submit Button
            item {
                Spacer(modifier = Modifier.height(16.dp))
                Button(
                    onClick = {
                        if (isSubmitting) return@Button
                        val isNameValid = customerName.isNotBlank()
                        val isPhoneValid = mobileNumber.isNotBlank()
                        val isModelValid = modelName.isNotBlank()

                        nameError = !isNameValid
                        phoneError = !isPhoneValid
                        modelError = !isModelValid

                        if (isNameValid && isPhoneValid && isModelValid) {
                            if (onSubmitWithPhotos != null && photos.isNotEmpty()) {
                                onSubmitWithPhotos(customerName, mobileNumber, selectedBrand, modelName, selectedProblem, pickupRequired, if (pickupRequired) address else "Drop-off at Shop", preferredDate, additionalDetails, photos)
                            } else onSubmitBooking(
                                customerName,
                                mobileNumber,
                                selectedBrand,
                                modelName,
                                selectedProblem,
                                pickupRequired,
                                if (pickupRequired) address else "Drop-off at Shop",
                                preferredDate,
                                additionalDetails
                            )
                        }
                    },
                    enabled = !isSubmitting,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("submit_repair_booking_btn"),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = ShopPrimaryBlue, contentColor = Color.White)
                ) {
                    if (isSubmitting) {
                        CircularProgressIndicator(
                            color = Color.White,
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Booking Repair...",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    } else {
                        Text(
                            text = "Book Repair Now",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                }
                if (!isCustomerAuthenticated) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Note: You will be prompted to sign in with your Google account to confirm booking.",
                        fontSize = 11.sp,
                        color = TextSecondary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            // Active Repair Trackers Section
            item {
                Spacer(modifier = Modifier.height(24.dp))
                Text(
                    text = "Track Your Repair Bookings (${trackedBookings.size})",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextMain
                )

                Spacer(modifier = Modifier.height(6.dp))

                if (trackedBookings.isEmpty()) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = BlackSurface),
                        border = BorderStroke(1.dp, BlackBorder)
                    ) {
                        Text(
                            text = "No active repairs tracked yet. Book above to get instant tracking ID!",
                            fontSize = 12.sp,
                            color = TextSecondary,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                } else {
                    trackedBookings.forEach { booking ->
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                                .testTag("active_booking_card_${booking.bookingId}"),
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(containerColor = BlackSurface),
                            border = BorderStroke(1.dp, BlackBorder),
                            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = booking.bookingId,
                                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                                        maxLines = 1,
                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = GoldHighlight
                                    )

                                    Surface(
                                        color = when (booking.status) {
                                            "Completed", "Delivered" -> ShopSuccessGreen
                                            "Cancelled" -> Color(0xFF991B1B)
                                            else -> Color(0xFF80651C)
                                        },
                                        shape = RoundedCornerShape(6.dp)
                                    ) {
                                        Text(
                                            text = booking.status.ifBlank { "Requested" },
                                            maxLines = 1,
                                            color = Color.White,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.height(6.dp))

                                Text(
                                    text = "${booking.brand} ${booking.model} • ${booking.problem}",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextMain
                                )

                                Text(
                                    text = "Estimated Repair Cost",
                                    fontSize = 11.sp,
                                    color = TextSecondary
                                )

                                val rawCost = booking.estimatedCost.trim()
                                val cost = rawCost.toLongOrNull()?.let { "₹" + java.text.NumberFormat.getIntegerInstance(java.util.Locale("en", "IN")).format(it) } ?: rawCost.ifBlank { "Estimate Pending" }
                                Text(cost, color = GoldHighlight, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                                Text("Slot: ${booking.preferredDate}", color = TextSecondary, fontSize = 11.sp)
                                if (booking.address.isNotBlank()) {
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = "Address: ${booking.address}",
                                        fontSize = 11.sp,
                                        color = TextSecondary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
